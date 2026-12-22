/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.util.render.font.FontRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Font.class)
abstract class FontMixin {
    // The splitter's width function and the text builder must see exactly the same glyph.
    @WrapOperation(method = {"lambda$new$0", "getGlyph"}, require = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GlyphSource;getGlyph(I)Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;"))
    private BakedGlyph spectrum$glyph(GlyphSource source, int codepoint, Operation<BakedGlyph> original,
                                      @Local(argsOnly = true) Style style) {
        if (FontDescription.DEFAULT.equals(style.getFont()) && !style.isObfuscated()) {
            final BakedGlyph glyph = FontRenderer.gameGlyph(codepoint, style.isBold());
            if (glyph != null) return glyph;
        }
        return original.call(source, codepoint);
    }
}
