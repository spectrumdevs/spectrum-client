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
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.SpecialGlyphs;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;

final class MinecraftGlyphs {
    // Vanilla glyphs draw in a nine-unit line with the baseline seven units from its top.
    static final float LINE_HEIGHT = 9;
    private static final float BASELINE = 7;

    private MinecraftGlyphs() {
    }

    static BakedGlyph find(int codepoint) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.font == null) {
            return null;
        }
        BakedGlyph glyph = client.font.getGlyphSource(FontDescription.DEFAULT).getGlyph(codepoint);
        return glyph.info() == SpecialGlyphs.MISSING ? null : glyph;
    }

    static float logicalScale(float size) {
        return size / LINE_HEIGHT;
    }

    static float advance(BakedGlyph glyph, boolean bold) {
        return glyph.info().getAdvance(bold) / LINE_HEIGHT;
    }

    static TextRenderable renderable(BakedGlyph glyph, boolean bold, int color) {
        float boldOffset = bold ? glyph.info().getBoldOffset() : 0;
        return glyph.createGlyph(0, -BASELINE, color, 0,
                bold ? Style.EMPTY.withBold(true) : Style.EMPTY, boldOffset, 0);
    }

    // Vanilla's glyph state uses its containing text's bounds. A mixed run supplies its own layer bounds.
    record BoundedGlyph(GlyphRenderState glyph, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return glyph.pipeline();
        }

        @Override
        public TextureSetup textureSetup() {
            return glyph.textureSetup();
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            glyph.buildVertices(vertices);
        }

        @Override
        public ScreenRectangle scissorArea() {
            return glyph.scissorArea();
        }
    }
}
