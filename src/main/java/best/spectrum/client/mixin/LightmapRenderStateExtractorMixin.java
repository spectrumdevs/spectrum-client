/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.render.modules.Fullbright;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightmapRenderStateExtractor.class)
abstract class LightmapRenderStateExtractorMixin {
    @Shadow
    private boolean needsUpdate;
    @Unique
    private boolean spectrum$fullbright;

    @Inject(method = "extract", at = @At("HEAD"))
    private void spectrum$refreshLightmap(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        final boolean enabled = ModuleManager.getInstance().find(Fullbright.class).orElseThrow().isEnabled();
        if (spectrum$fullbright != enabled) {
            needsUpdate = true;
            spectrum$fullbright = enabled;
        }
    }

    @Inject(method = "extract", at = @At("TAIL"))
    private void spectrum$applyFullbright(LightmapRenderState state, float partialTick, CallbackInfo ci) {
        if (spectrum$fullbright) {
            state.ambientColor = LightmapRenderStateExtractor.WHITE;
            state.darknessEffectScale = 0F;
            state.bossOverlayWorldDarkening = 0F;
        }
    }
}
