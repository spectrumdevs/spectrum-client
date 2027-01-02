/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.sodium;

import best.spectrum.client.util.render.RearViewRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ShaderCompilationParameters;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer", remap = false)
abstract class ShaderChunkRendererMixin {
    // Sodium reads the player's fog options even when the pass has no separate sky or cloud textures.
    @ModifyExpressionValue(method = "begin", at = @At(value = "NEW",
            target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/shader/ShaderCompilationParameters;"))
    private ShaderCompilationParameters spectrum$rearFog(ShaderCompilationParameters parameters) {
        if (!RearViewRenderer.INSTANCE.isRendering()) return parameters;
        return new ShaderCompilationParameters(parameters.pass(), parameters.stage(), false, false,
                parameters.useWaterMask(), parameters.useSphericalFog(), parameters.vertexType());
    }
}
