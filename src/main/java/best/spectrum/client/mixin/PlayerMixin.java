/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.KeepSprint;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class PlayerMixin {
    @WrapOperation(method = "causeExtraKnockback", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 spectrum$attackSlowdown(Vec3 velocity, double x, double y, double z, Operation<Vec3> original) {
        if ((Object) this instanceof LocalPlayer) {
            final KeepSprint keepSprint = ModuleManager.getInstance().active(KeepSprint.class).orElse(null);
            if (keepSprint != null) {
                final double slowdown = keepSprint.slowdownFraction();
                return original.call(velocity, Mth.lerp(slowdown, 1D, x), y, Mth.lerp(slowdown, 1D, z));
            }
        }
        return original.call(velocity, x, y, z);
    }

    @WrapWithCondition(method = "causeExtraKnockback", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;setSprinting(Z)V"))
    private boolean spectrum$stopSprinting(Player player, boolean sprinting) {
        return !(player instanceof LocalPlayer) || ModuleManager.getInstance().active(KeepSprint.class)
                .map(keepSprint -> keepSprint.slowdownFraction() == 1D).orElse(true);
    }
}
