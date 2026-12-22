/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.util.render.GuiCompositor;
import best.spectrum.client.util.render.font.FontRenderer;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.WindowRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
    @Shadow @Final private GuiRenderState renderState;

    @Inject(method = "prepareText", at = @At("RETURN"))
    private void spectrum$flushGlyphs(CallbackInfo ci) {
        FontRenderer.flushGlyphs();
    }

    @ModifyArg(method = "lambda$prepareText$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font$PreparedText;visit(Lnet/minecraft/client/gui/Font$GlyphVisitor;)V"))
    private Font.GlyphVisitor spectrum$guiText(Font.GlyphVisitor vanilla, @Local(argsOnly = true) GuiTextRenderState text) {
        return FontRenderer.guiVisitor(vanilla, text, renderState,
                GuiCompositor.usesFramebufferCoordinates((GuiRenderer) (Object) this));
    }

    @Redirect(method = {"draw", "tryEnableScissor", "preparePictureInPicture"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/state/WindowRenderState;guiScale:I"), require = 4)
    private int spectrum$usePhysicalGuiPixels(WindowRenderState window) {
        return GuiCompositor.usesFramebufferCoordinates((GuiRenderer) (Object) this) ? 1 : window.guiScale;
    }
}
