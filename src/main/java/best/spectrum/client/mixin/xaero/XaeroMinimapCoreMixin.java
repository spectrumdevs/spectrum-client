/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.util.render.RearViewRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "xaero.common.core.XaeroMinimapCore", remap = false)
abstract class XaeroMinimapCoreMixin {
    @Inject(method = "onWorldModelViewMatrix", at = @At("HEAD"), cancellable = true)
    private static void spectrum$keepMainWaypointView(CallbackInfo callback) {
        if (RearViewRenderer.INSTANCE.isRendering()) {
            callback.cancel();
        }
    }
}
