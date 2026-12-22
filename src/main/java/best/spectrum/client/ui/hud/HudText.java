/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import com.mojang.blaze3d.font.GlyphProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

public final class HudText {
    public static final float SIZE = 18;
    public static final Weight WEIGHT = FontRenderer.HUD_WEIGHT;
    public static final int LABEL = 0xff9ed5ff;

    private HudText() {
    }

    public static float width(String text) {
        return width(Language.getInstance().getVisualOrder(FormattedText.of(text)));
    }

    public static float width(Component text) {
        return width(text.getVisualOrderText());
    }

    private static float width(FormattedCharSequence text) {
        final Font font = Minecraft.getInstance().font;
        final float advance = FontRenderer.withHudTextFont(() -> font.getSplitter().stringWidth(text));
        return advance * height() / font.lineHeight;
    }

    public static float height() {
        return FontRenderer.scaledSize(SIZE);
    }

    public static void draw(GuiCanvas canvas, String text, float x, float y, int color, boolean shadow) {
        draw(canvas, Language.getInstance().getVisualOrder(FormattedText.of(text)), x, y, color, shadow);
    }

    public static void draw(GuiCanvas canvas, Component text, float x, float y, int color, boolean shadow) {
        draw(canvas, text.getVisualOrderText(), x, y, color, shadow);
    }

    private static void draw(GuiCanvas canvas, FormattedCharSequence text, float x, float y, int color,
                             boolean shadow) {
        final int argb = canvas.faded(color);
        if (argb >>> 24 == 0) return;

        final Font font = Minecraft.getInstance().font;
        final float scale = height() / font.lineHeight;
        final float baseline = FontRenderer.baseline(SIZE, WEIGHT, height());
        final Matrix3x2fStack pose = canvas.graphics().pose();
        pose.pushMatrix().translate(x, y + baseline - GlyphProvider.BASELINE * scale).scale(scale);
        try {
            FontRenderer.withHudTextFont(() -> {
                canvas.graphics().text(font, text, 0, 0, argb, shadow);
                return null;
            });
        } finally {
            pose.popMatrix();
        }
    }
}
