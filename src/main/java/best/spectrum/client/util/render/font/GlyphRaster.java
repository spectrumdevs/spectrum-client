/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.WindowRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

import java.util.List;

/** Maps a line's logical font size to the pixels it covers in the current render target. */
final class GlyphRaster {
    private static final int PHASES = 4;
    private static final int FIXED_POINT = 64;
    final float pixelX;
    final float pixelY;
    private final GlyphAtlas atlas;
    private final int emX;
    private final int emY;
    private final float densityX;
    private final float densityY;
    private final float offsetX;
    private final float offsetY;
    private final boolean alignedX;
    private final boolean alignedY;

    GlyphRaster(GlyphAtlas atlas, Matrix3x2fc pose, float size, boolean physicalPixels, boolean gameText) {
        this.atlas = atlas;
        final GameRenderer renderer = Minecraft.getInstance().gameRenderer;
        final WindowRenderState window = renderer.gameRenderState().windowRenderState;
        final int guiScale = physicalPixels ? 1 : window.guiScale;
        pixelX = (float) renderer.mainRenderTarget().width * guiScale / window.width;
        pixelY = (float) renderer.mainRenderTarget().height * guiScale / window.height;
        offsetX = pose.m20() * pixelX;
        offsetY = pose.m21() * pixelY;
        final boolean upright = pose.m01() == 0 && pose.m10() == 0 && pose.m00() > 0 && pose.m11() > 0;
        // A slightly denser horizontal mask supports fractional advances without caching four copies per glyph.
        alignedX = upright && !gameText && pose.m00() == pose.m11();
        alignedY = upright && (!gameText || pose.m11() == 1);
        final float x = upright ? pose.m00() * pixelX : (float) Math.hypot(pose.m00() * pixelX, pose.m01() * pixelY);
        final float y = upright ? pose.m11() * pixelY : (float) Math.hypot(pose.m10() * pixelX, pose.m11() * pixelY);
        emX = rasterSize(size * x, alignedX);
        emY = rasterSize(size * y, alignedY);
        densityX = alignedX ? x : emX / (FIXED_POINT * size);
        densityY = alignedY ? y : emY / (FIXED_POINT * size);
    }

    private int rasterSize(float pixels, boolean aligned) {
        if (!(pixels > 0) || pixels > 32_768) return 0;
        if (aligned) return Math.max(FIXED_POINT, (int) Math.ceil(pixels * FIXED_POINT));

        // Reuse a slightly oversampled mask through small zoom changes. All motion stays in the vertices.
        return atlas.filteredSize(pixels) * FIXED_POINT;
    }

    Quad quad(FontFace face, FontFace.Metrics metrics, GlyphAtlas.Glyph previous, float x, float baseline,
              int color, int shadow, float shadowOffset, boolean italic) {
        if (emX == 0 || emY == 0) return null;
        final Placement horizontal = placement(x, densityX, offsetX, alignedX);
        final Placement vertical = placement(baseline, densityY, offsetY, alignedY);
        final GlyphAtlas.Glyph glyph = atlas.get(face, metrics, emX, emY, horizontal.phase, vertical.phase, previous);
        if (glyph == null) return null;

        final float left = horizontal.origin + glyph.left() / densityX;
        final float top = vertical.origin + glyph.top() / densityY;
        final float width = glyph.width() / densityX;
        final float height = glyph.height() / densityY;
        final float shear = italic ? (baseline - top - 3) * 0.25f : 0;
        return new Quad(glyph, left + shear, top, width, height, italic ? -height * 0.25f : 0,
                color, shadow, shadowOffset);
    }

    private static Placement placement(float position, float density, float offset, boolean aligned) {
        if (!aligned) return new Placement(position, 0);
        // Keep the quad on physical pixels and encode its fractional origin in the coverage mask.
        final int subpixel = Math.round((position * density + offset) * PHASES);
        final float origin = (Math.floorDiv(subpixel, PHASES) - offset) / density;
        return new Placement(origin, Math.floorMod(subpixel, PHASES) * (FIXED_POINT / PHASES));
    }

    private record Placement(float origin, int phase) {
    }

    record Quad(GlyphAtlas.Glyph glyph, float x, float y, float width, float height, float shear,
                int color, int shadow, float shadowOffset) {
    }

    record Mesh(TextureSetup textureSetup, Matrix3x2fc pose, List<Quad> quads,
                ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return FontRenderer.PIPELINE;
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            for (final Quad quad : quads) {
                if (quad.shadow != 0) {
                    write(vertices, quad, quad.shadowOffset, quad.shadow);
                }
                write(vertices, quad, 0, quad.color);
            }
        }

        private void write(VertexConsumer vertices, Quad quad, float offset, int color) {
            final GlyphAtlas.Glyph glyph = quad.glyph;
            final float x = quad.x + offset;
            final float y = quad.y + offset;
            final float bottom = y + quad.height;
            vertex(vertices, x, y, glyph.u0(), glyph.v0(), color);
            vertex(vertices, x + quad.shear, bottom, glyph.u0(), glyph.v1(), color);
            vertex(vertices, x + quad.shear + quad.width, bottom, glyph.u1(), glyph.v1(), color);
            vertex(vertices, x + quad.width, y, glyph.u1(), glyph.v0(), color);
        }

        private void vertex(VertexConsumer vertices, float x, float y, float u, float v, int color) {
            vertices.addVertex(pose.m00() * x + pose.m10() * y + pose.m20(),
                            pose.m01() * x + pose.m11() * y + pose.m21(), 0)
                    .setUv(u, v)
                    .setColor(color);
        }
    }
}
