/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.JumpEvent;
import best.spectrum.client.event.PlayerTravelEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.movement.modules.MountFly;
import best.spectrum.client.module.impl.movement.modules.Speed;
import best.spectrum.client.util.rotation.RotationManager;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    @ModifyExpressionValue(method = "jumpFromGround", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F"))
    private float spectrum$sprintJumpYaw(float yaw) {
        return (Object) this instanceof LocalPlayer player ? RotationManager.getInstance().movementYaw(player, yaw) : yaw;
    }

    @Inject(method = "jumpFromGround", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;getDeltaMovement()Lnet/minecraft/world/phys/Vec3;"
    ), cancellable = true)
    private void spectrum$preJump(CallbackInfo callback) {
        if ((Object) this instanceof LocalPlayer player) {
            JumpEvent.Pre event = new JumpEvent.Pre(player);
            EventManager.getInstance().post(event);
            if (event.isCancelled()) {
                callback.cancel();
            }
        }
    }

    @Inject(method = "jumpFromGround", at = @At("TAIL"))
    private void spectrum$postJump(CallbackInfo callback) {
        if ((Object) this instanceof LocalPlayer player) {
            EventManager.getInstance().post(new JumpEvent.Post(player));
        }
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private void spectrum$playerTravel(LivingEntity entity, Vec3 input, Operation<Void> original) {
        if (entity instanceof LocalPlayer player) {
            final PlayerTravelEvent event = new PlayerTravelEvent(player, input);
            EventManager.getInstance().post(event);
            if (event.isCancelled()) return;
        }
        original.call(entity, input);
    }

    @ModifyArg(method = "handleRelativeFrictionAndCalculateMovement", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private Vec3 spectrum$speed(Vec3 movement) {
        if (!((Object) this instanceof LocalPlayer player)) return movement;
        final Speed speed = ModuleManager.getInstance().active(Speed.class).orElse(null);
        return speed == null ? movement : speed.adjustMovement(player, movement);
    }

    @WrapWithCondition(method = "travelRidden", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private boolean spectrum$mountTravel(LivingEntity mount, Vec3 input, @Local(argsOnly = true) Player rider) {
        if (!(rider instanceof LocalPlayer player)) return true;
        final MountFly mountFly = ModuleManager.getInstance().active(MountFly.class).orElse(null);
        if (mountFly == null) return true;

        mountFly.travel(mount, player);
        return false;
    }
}
