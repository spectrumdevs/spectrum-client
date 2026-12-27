/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.minihud;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.hud.HudText;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.ui.hud.HudWidget.Size;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import fi.dy.masa.malilib.config.HudAlignment;
import fi.dy.masa.minihud.config.Configs;
import net.minecraft.network.chat.Component;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MiniHudWidget implements HudWidget.Painter {
    private static final String TITLE = "MiniHUD";
    private static final List<String> SAMPLE_LINES = List.of("FPS: 144", "Time: 12:00", "Facing: north");
    private final BooleanSetting showTitle = BooleanSetting.builder("show-title")
            .description("MiniHUD title above the text").build();
    private final BooleanSetting disableTextBackdrop = BooleanSetting.builder("disable-text-backdrop")
            .displayName("Hide Text Background")
            .defaultValue(true)
            .description("MiniHUD text without a background")
            .build();
    private final AnimationManager animations = new AnimationManager();
    private final Map<RowKey, Row> rows = new LinkedHashMap<>();
    private List<String> capturedLines;
    private List<RowKey> capturedKeys = List.of();
    private boolean prepared;
    private boolean sample;
    private boolean background;
    private boolean shadow;
    private int color = 0xffe0e0e0;
    private int backgroundColor;
    private HudAlignment alignment = HudAlignment.TOP_LEFT;
    private int nativeHeight = 9;
    private float textHeight;
    private float gap;
    private float leftPad;
    private float shadowPad;
    private float titleOpacity;

    @Override
    public List<Setting<?>> settings() {
        return List.of(showTitle, disableTextBackdrop);
    }

    @Override
    public void beginFrame() {
        if (!prepared && !rows.isEmpty()) {
            clearRows();
        }
        prepared = false;
        capturedLines = null;
        capturedKeys = List.of();
    }

    void capture(List<String> lines, List<RowKey> keys, int color, int backgroundColor,
                 HudAlignment alignment, boolean background, boolean shadow, int nativeHeight) {
        capturedLines = lines;
        capturedKeys = keys;
        this.color = color;
        this.backgroundColor = backgroundColor;
        this.alignment = alignment;
        this.background = background;
        this.shadow = shadow;
        this.nativeHeight = Math.max(1, nativeHeight);
    }

    @Override
    public boolean prepare(boolean preview, boolean animate) {
        final boolean live = capturedLines != null && !capturedLines.isEmpty();
        if (!live && !preview) {
            if (!rows.isEmpty()) {
                clearRows();
            }
            return false;
        }
        final boolean useSample = !live;
        if (sample != useSample) {
            clearRows();
        }
        sample = useSample;
        if (sample) {
            color = Configs.Colors.TEXT_COLOR.getIntegerValue();
            backgroundColor = Configs.Colors.TEXT_BACKGROUND_COLOR.getIntegerValue();
            alignment = (HudAlignment) Configs.Generic.HUD_ALIGNMENT.getOptionListValue();
            background = Configs.Generic.USE_TEXT_BACKGROUND.getBooleanValue();
            shadow = Configs.Generic.USE_FONT_SHADOW.getBooleanValue();
            nativeHeight = 9;
        }

        final List<String> lines = live ? capturedLines : SAMPLE_LINES;
        final boolean hadRows = !rows.isEmpty();
        animations.beginFrame(animate);
        titleOpacity = animations.animate(showTitle, showTitle.get(), Motion.REVEAL);
        for (Row row : rows.values()) {
            row.present = false;
        }
        for (int i = 0; i < lines.size(); i++) {
            final RowKey key = live && i < capturedKeys.size() ? capturedKeys.get(i)
                    : new RowKey(sample ? "sample" : "untyped", i);
            final Row row = rows.computeIfAbsent(key, ignored -> new Row());
            row.setText(lines.get(i));
            row.present = true;
            row.position = animations.animate(row, (float) i, Motion.REVEAL);
        }

        final Iterator<Row> iterator = rows.values().iterator();
        while (iterator.hasNext()) {
            final Row row = iterator.next();
            row.opacity = animations.animate(row.reveal, row.present, Motion.REVEAL, hadRows ? 0f : 1f);
            if (!row.present && row.opacity == 0) {
                animations.remove(row);
                animations.remove(row.reveal);
                iterator.remove();
            }
        }
        prepared = true;
        return true;
    }

    private boolean showTextBackdrop() {
        return background && !disableTextBackdrop.get();
    }

    @Override
    public Size measure() {
        textHeight = HudText.height();
        gap = 2 * textHeight / nativeHeight;
        leftPad = showTextBackdrop() ? gap : 0;
        shadowPad = shadow ? textHeight / nativeHeight : 0;
        float width = showTitle.get() ? HudText.width(TITLE) : 0;
        int lines = showTitle.get() ? 1 : 0;
        for (Row row : rows.values()) {
            if (!row.present) continue;
            row.measure();
            width = Math.max(width, row.width);
            lines++;
        }
        // HudWidget animates toward these final bounds in lockstep with the neighboring tiles.
        final float height = leftPad + lines * (textHeight + gap) - gap + shadowPad;
        return new Size(width + leftPad + shadowPad, height);
    }

    @Override
    public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
        if (!prepared) return;

        if (titleOpacity > 0) {
            HudText.draw(canvas, TITLE, x + rowLeft(width, HudText.width(TITLE)), y,
                    fade(HudText.LABEL, titleOpacity), false);
        }
        // Draw fading rows first, so incoming lines remain legible as their positions cross.
        for (Row row : rows.values()) {
            if (!row.present) {
                drawRow(canvas, row, x, y, width);
            }
        }
        for (Row row : rows.values()) {
            if (row.present) {
                drawRow(canvas, row, x, y, width);
            }
        }
    }

    private float rowTop(Row row) {
        return leftPad + (titleOpacity + row.position) * (textHeight + gap);
    }

    private float rowLeft(float width, float lineWidth) {
        final float spare = Math.max(0, width - lineWidth - leftPad - shadowPad);
        return leftPad + switch (alignment) {
            case TOP_RIGHT, CENTER_RIGHT, BOTTOM_RIGHT -> spare;
            case TOP_CENTER, CENTER, BOTTOM_CENTER -> spare / 2;
            default -> 0;
        };
    }

    private void drawRow(GuiCanvas canvas, Row row, float x, float y, float width) {
        if (row.opacity == 0) return;

        final float left = x + rowLeft(width, row.width);
        final float top = y + rowTop(row);
        if (showTextBackdrop()) {
            canvas.rect(left - leftPad, top - leftPad, row.width + leftPad, textHeight + gap,
                    fade(backgroundColor, row.opacity));
        }
        HudText.draw(canvas, row.formatted, left, top, fade(color, row.opacity), shadow);
    }

    private static int fade(int color, float opacity) {
        return (color & 0x00ffffff) | (Math.round((color >>> 24) * opacity) << 24);
    }

    private void clearRows() {
        rows.clear();
        animations.clear();
        prepared = false;
    }

    record RowKey(Object type, int ordinal) {
    }

    private static final class Row {
        private final Object reveal = new Object();
        private String text;
        private Component formatted;
        private int fontRevision;
        private boolean present;
        private float width;
        private float opacity;
        private float position;

        private void setText(String text) {
            if (!text.equals(this.text)) {
                this.text = text;
                formatted = Component.literal(text);
                fontRevision = -1;
            }
        }

        private void measure() {
            if (fontRevision != FontRenderer.revision()) {
                fontRevision = FontRenderer.revision();
                width = HudText.width(formatted);
            }
        }
    }
}
