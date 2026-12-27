/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.HUD;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
    @Unique
    private static final String FILL = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V";

    // Measure the header, player grid and footer. The remaining fill runs once per player inside the grid.
    @WrapOperation(method = "extractContents", at = {
            @At(value = "INVOKE", target = FILL, ordinal = 0),
            @At(value = "INVOKE", target = FILL, ordinal = 1),
            @At(value = "INVOKE", target = FILL, ordinal = 3)
    }, require = 3)
    private void spectrum$measurePlayerList(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom,
                                            int color, Operation<Void> original) {
        ModuleManager.getInstance().active(HUD.class).ifPresent(hud -> hud.includePlayerList(left, top, right, bottom));
        original.call(graphics, left, top, right, bottom, color);
    }
}
