/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import net.minecraft.client.input.KeyEvent;

import static best.spectrum.client.util.render.Renderer2d.BOTTOM_LEFT;
import static best.spectrum.client.util.render.Renderer2d.BOTTOM_RIGHT;

final class PanelSwitcher {
    private static final float HEIGHT = 24;
    private static final float TAB_WIDTH = 92;
    private static final float TEXT_SIZE = 12.5f;

    static boolean matchesShortcut(KeyEvent event) {
        // Tab alone moves focus forward. Ctrl+Shift+Tab moves it backward.
        return event.isCycleFocus() && event.hasControlDown() != event.hasShiftDown();
    }

    static Rect bounds(GuiViewport view) {
        final float scale = Math.clamp(view.boardScale(), .8f, 1f) / view.boardScale();
        final float tabWidth = Math.max(TAB_WIDTH, FontRenderer.width("HUD Editor", TEXT_SIZE, Weight.BOLD) + 16);
        final float left = view.snap(view.width() / 2 - tabWidth * scale);
        return new Rect(left, 0, view.width() - 2 * left, view.snap(HEIGHT * scale));
    }

    static void draw(GuiCanvas canvas, float progress, float mouseX, float mouseY) {
        final Rect bar = bounds(canvas.viewport());
        final float half = bar.width() / 2;
        final float radius = bar.height() / 4;
        canvas.graphics().nextStratum();
        canvas.roundedRect(bar.x(), 0, bar.width(), bar.height(), radius, BOTTOM_LEFT | BOTTOM_RIGHT, 0xf209213e);
        if (bar.contains(mouseX, mouseY)) {
            final boolean left = mouseX < canvas.width() / 2;
            canvas.roundedRect(left ? bar.x() : bar.x() + half, 0, half, bar.height(), radius,
                    left ? BOTTOM_LEFT : BOTTOM_RIGHT, 0x403e8cca);
        }
        final float stroke = canvas.snap(bar.height() / 12);
        canvas.rect(canvas.snap(bar.x() + half * progress + radius), bar.bottom() - stroke,
                half - 2 * radius, stroke, 0xffb1ddfc);
        label(canvas, bar, "ClickGUI", bar.x() + half / 2, progress < .5f);
        label(canvas, bar, "HUD Editor", bar.right() - half / 2, progress >= .5f);
    }

    private static void label(GuiCanvas canvas, Rect bar, String text, float center, boolean selected) {
        final float size = TEXT_SIZE * bar.height() / HEIGHT;
        final Weight weight = selected ? Weight.BOLD : Weight.MEDIUM;
        canvas.text(text, center - FontRenderer.width(text, size, weight) / 2,
                FontRenderer.baseline(size, weight, bar.height()), size, weight,
                selected ? CategoryPanel.INK : 0xffb0c9df);
    }

    private PanelSwitcher() {
    }
}
