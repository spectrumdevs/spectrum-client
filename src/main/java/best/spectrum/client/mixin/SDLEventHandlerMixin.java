/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.mojang.blaze3d.platform.SDLEventHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SDLEventHandler.class)
abstract class SDLEventHandlerMixin {
    @Inject(method = "flushInputEvents", at = @At("RETURN"))
    private void spectrum$resetClickGuiGesture(CallbackInfo callback) {
        ClickGuiController.resetBaseGesture();
    }
}
