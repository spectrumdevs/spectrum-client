/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.util.placement.PlacementManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @Inject(method = "setServerVerifiedBlockState", at = @At("TAIL"))
    private void spectrum$serverBlock(BlockPos pos, BlockState state, int flags, CallbackInfo callback) {
        PlacementManager.getInstance().blockUpdate((ClientLevel) (Object) this, pos, state, false);
    }

    @Inject(method = "syncBlockState", at = @At("TAIL"))
    private void spectrum$reconcileBlock(BlockPos pos, BlockState state, Vec3 playerPosition, CallbackInfo callback) {
        PlacementManager.getInstance().blockUpdate((ClientLevel) (Object) this, pos, state, true);
    }
}
