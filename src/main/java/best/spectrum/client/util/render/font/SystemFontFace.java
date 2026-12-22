/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphMetrics;
import java.awt.font.GlyphVector;
import java.awt.font.LineMetrics;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Map;

final class SystemFontFace implements FontFace {
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);
    // Measure above the smallest render sizes so AWT preserves fractional design metrics.
    private static final int METRICS_EM = 64;
    private static final double FIXED_POINT = 64;
    private static final int MAX_BITMAP_PIXELS = 16 * 1024 * 1024;

    private final Font font;
    private final Metrics missing;
    private final float lineCenterToBaseline;
    private final Int2ObjectOpenHashMap<Metrics> metricsByCodepoint = new Int2ObjectOpenHashMap<>();

    SystemFontFace(String family, FontRenderer.Weight weight) {
        final float fontWeight = switch (weight) {
            case REGULAR -> TextAttribute.WEIGHT_REGULAR;
            case MEDIUM -> TextAttribute.WEIGHT_MEDIUM;
            case BOLD -> TextAttribute.WEIGHT_BOLD;
        };
        font = new Font(family, Font.PLAIN, METRICS_EM).deriveFont(Map.of(TextAttribute.WEIGHT, fontWeight));
        if (!font.getFamily(Locale.ENGLISH).equalsIgnoreCase(family)) {
            throw new IllegalArgumentException("Unavailable system font family " + family);
        }

        missing = measure(glyph(font.getMissingGlyphCode()));
        final LineMetrics line = font.getLineMetrics("Hg", CONTEXT);
        lineCenterToBaseline = (line.getAscent() - line.getDescent()) / (2 * METRICS_EM);
    }

    @Override
    public Metrics metrics(int codepoint) {
        final Metrics metrics = metricsByCodepoint.computeIfAbsent(codepoint, this::loadMetrics);
        return metrics == missing ? null : metrics;
    }

    @Override
    public Metrics missing() {
        return missing;
    }

    @Override
    public float lineCenterToBaseline() {
        return lineCenterToBaseline;
    }

    private Metrics loadMetrics(int codepoint) {
        if (!Character.isValidCodePoint(codepoint) || !font.canDisplay(codepoint)) return missing;

        final GlyphVector vector = font.createGlyphVector(CONTEXT, Character.toString(codepoint));
        if (vector.getGlyphCode(0) == missing.index()) return missing;

        final Metrics metrics = measure(vector);
        // AWT can map bitmap emoji to a glyph index without providing a scalable outline.
        if (Character.isEmoji(codepoint) && metrics.width() == 0 && metrics.height() == 0) return missing;
        return metrics;
    }

    private static Metrics measure(GlyphVector vector) {
        final GlyphMetrics metrics = vector.getGlyphMetrics(0);
        final Rectangle2D bounds = metrics.getBounds2D();
        return new Metrics(vector.getGlyphCode(0), metrics.getAdvanceX() / METRICS_EM,
                (float) bounds.getX() / METRICS_EM, (float) bounds.getY() / METRICS_EM,
                (float) bounds.getWidth() / METRICS_EM, (float) bounds.getHeight() / METRICS_EM);
    }

    @Override
    public Bitmap rasterize(int index, int emX, int emY, int shiftX, int shiftY) {
        final AffineTransform transform = new AffineTransform(emX / (FIXED_POINT * METRICS_EM), 0,
                0, emY / (FIXED_POINT * METRICS_EM), shiftX / FIXED_POINT, shiftY / FIXED_POINT);
        final Shape outline = transform.createTransformedShape(glyph(index).getGlyphOutline(0));
        final Rectangle bounds = outline.getBounds();
        if (bounds.isEmpty() || (long) bounds.width * bounds.height > MAX_BITMAP_PIXELS) return null;

        final BufferedImage image = new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_BYTE_GRAY);
        final Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(Color.WHITE);
            graphics.translate(-(double) bounds.x, -(double) bounds.y);
            graphics.fill(outline);
        } finally {
            graphics.dispose();
        }

        final byte[] coverage = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        return new Bitmap(bounds.width, bounds.height, bounds.x, bounds.y, ByteBuffer.wrap(coverage), bounds.width);
    }

    private GlyphVector glyph(int index) {
        return font.createGlyphVector(CONTEXT, new int[] {index});
    }

    @Override
    public void close() {
        // AWT owns the font resources.
    }
}
