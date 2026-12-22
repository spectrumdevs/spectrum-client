/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.compat.HudHook;
import best.spectrum.client.compat.xaero.XaeroWidget;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.module.MinimapSession", remap = false)
abstract class MinimapSessionMixin implements HudHook {
    // XaeroPlus redirects the caller of these getters. Scope the result to Spectrum's extraction instead.
    @ModifyReturnValue(method = {"getHideMinimapUnderScreen", "getHideMinimapUnderF3"}, at = @At("RETURN"), require = 2)
    private boolean spectrum$screenVisibility(boolean original) {
        return original && !XaeroWidget.extracting();
    }
}
