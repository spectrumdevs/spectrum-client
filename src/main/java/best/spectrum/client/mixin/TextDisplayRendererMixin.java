/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.util.render.font.FontRenderer;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(DisplayRenderer.TextDisplayRenderer.class)
abstract class TextDisplayRendererMixin {
    // Vanilla inlines Font.lineHeight here for both the background and the distance between lines.
    @ModifyConstant(method = "submitInner", constant = @Constant(intValue = 9))
    private int spectrum$lineHeight(int height) {
        return height + FontRenderer.extraLineHeight(height);
    }

    @ModifyArg(method = "submitInner", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"), index = 2)
    private float spectrum$centerLine(float y) {
        return y + FontRenderer.extraLineHeight(9) * 0.5f;
    }
}
