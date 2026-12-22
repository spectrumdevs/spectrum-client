/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
abstract class MainMixin {
    // Run before ViaFabricPlus's HEAD worker (order 1000) until it waits for vanilla version detection.
    @Inject(method = "main", at = @At("HEAD"), order = 900)
    private static void spectrum$detectVersionBeforeViaFabricPlus(CallbackInfo ci) {
        if (FabricLoader.getInstance().isModLoaded("viafabricplus")) {
            SharedConstants.tryDetectVersion();
        }
    }
}
