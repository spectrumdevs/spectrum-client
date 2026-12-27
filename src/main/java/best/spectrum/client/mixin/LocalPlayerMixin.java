/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.movement.modules.Flight;
import best.spectrum.client.module.impl.player.modules.NoSlow;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
    @Shadow @Final protected Minecraft minecraft;
    @Shadow private double xLast;
    @Shadow private double yLast;
    @Shadow private double zLast;
    @Shadow private float yRotLast;
    @Shadow private float xRotLast;
    @Shadow private int positionReminder;
    @Shadow private boolean lastOnGround;
    @Shadow private boolean lastHorizontalCollision;
    @Shadow private boolean autoJumpEnabled;

    @Unique private Vec3 spectrum$lastReplacementPosition;

    @ModifyExpressionValue(method = {"sendPosition", "sendChanges"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getYRot()F"), require = 2)
    private float spectrum$movementYaw(float yaw) {
        return RotationManager.getInstance().movementYaw((LocalPlayer) (Object) this, yaw);
    }

    @ModifyExpressionValue(method = {"sendPosition", "sendChanges"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;getXRot()F"), require = 2)
    private float spectrum$movementPitch(float pitch) {
        return RotationManager.getInstance().movementPitch((LocalPlayer) (Object) this, pitch);
    }

    @Inject(method = "sendPosition", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;sendIsSprintingIfNeeded()V", shift = At.Shift.AFTER),
            cancellable = true)
    private void spectrum$sendMovement(CallbackInfo callback) {
        final LocalPlayer player = (LocalPlayer) (Object) this;
        final SendMovementPacketsEvent.Pre event = new SendMovementPacketsEvent.Pre(player);
        EventManager.getInstance().post(event);
        if (event.isCancelled()) {
            final ServerboundMovePlayerPacket.PosRot replacement = event.replacement();
            if (replacement != null) {
                player.connection.send(replacement);
                spectrum$lastReplacementPosition = new Vec3(replacement.getX(player.getX()),
                        replacement.getY(player.getY()), replacement.getZ(player.getZ()));
            }
        } else if (spectrum$lastReplacementPosition != null) {
            final RotationManager rotations = RotationManager.getInstance();
            final float yaw = rotations.movementYaw(player, player.getYRot());
            final float pitch = rotations.movementPitch(player, player.getXRot());
            // Relative to the replacement, the whole pose may have changed even if the player stood still.
            if (player.position().distanceToSqr(spectrum$lastReplacementPosition) > 81D) {
                for (int i = 0; i < 2; i++) {
                    player.connection.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, pitch,
                            player.onGround(), player.horizontalCollision), null, false);
                }
            }
            player.connection.send(new ServerboundMovePlayerPacket.PosRot(player.position(), yaw, pitch,
                    player.onGround(), player.horizontalCollision));
            xLast = player.getX();
            yLast = player.getY();
            zLast = player.getZ();
            yRotLast = yaw;
            xRotLast = pitch;
            positionReminder = 0;
            lastOnGround = player.onGround();
            lastHorizontalCollision = player.horizontalCollision;
            spectrum$lastReplacementPosition = null;
        } else {
            // Correct a stale cache without hiding a look change that vanilla would send with movement.
            final RotationManager rotations = RotationManager.getInstance();
            final Rotation sent = rotations.lastSent();
            if (sent != null && yRotLast == rotations.movementYaw(player, player.getYRot())
                    && xRotLast == rotations.movementPitch(player, player.getXRot())) {
                yRotLast = sent.yaw();
                xRotLast = sent.pitch();
            }
            return;
        }

        autoJumpEnabled = minecraft.options.autoJump().get();
        EventManager.getInstance().post(new SendMovementPacketsEvent.Post(player));
        callback.cancel();
    }

    @Inject(method = "sendPosition", at = @At("TAIL"))
    private void spectrum$movementSent(CallbackInfo callback) {
        EventManager.getInstance().post(new SendMovementPacketsEvent.Post((LocalPlayer) (Object) this));
    }

    @WrapOperation(method = "sendChanges", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V",
            ordinal = 1))
    private void spectrum$vehicleMovement(ClientPacketListener connection, Packet<?> packet, Operation<Void> original) {
        final LocalPlayer player = (LocalPlayer) (Object) this;
        final SendMovementPacketsEvent.Pre event = new SendMovementPacketsEvent.Pre(player);
        EventManager.getInstance().post(event);
        if (!event.isCancelled()) {
            original.call(connection, packet);
        } else if (event.replacement() != null) {
            original.call(connection, event.replacement());
        }
        EventManager.getInstance().post(new SendMovementPacketsEvent.Post(player));
    }

    @ModifyReturnValue(method = "itemUseSpeedMultiplier", at = @At("RETURN"))
    private float spectrum$itemUseSpeed(float multiplier) {
        final NoSlow noSlow = spectrum$noSlow();
        if (multiplier >= 1F || noSlow == null) return multiplier;

        final LocalPlayer player = (LocalPlayer) (Object) this;
        final boolean jumping = player.onGround() && player.input.keyPresses.jump() && player.noJumpDelay == 0
                && !player.isInLiquid();
        return noSlow.removesSlowdown(player.tickCount, jumping) ? 1F : multiplier;
    }

    @ModifyReturnValue(method = "isSlowDueToUsingItem", at = @At("RETURN"))
    private boolean spectrum$itemPreventsSprinting(boolean slow) {
        final NoSlow noSlow = spectrum$noSlow();
        return noSlow != null ? !noSlow.allowsSprinting() : slow;
    }

    // Vanilla also checks this when deciding whether to end an existing sprint.
    @ModifyReturnValue(method = "isSprintingPossible", at = @At("RETURN"))
    private boolean spectrum$canSprintWhileUsingItem(boolean possible) {
        final NoSlow noSlow = spectrum$noSlow();
        return possible && (noSlow == null || noSlow.allowsSprinting());
    }

    @Unique
    private @Nullable NoSlow spectrum$noSlow() {
        final LocalPlayer player = (LocalPlayer) (Object) this;
        if (!player.isUsingItem()) return null;
        return ModuleManager.getInstance().active(NoSlow.class)
                .filter(noSlow -> noSlow.appliesTo(player.getUseItem())).orElse(null);
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/player/Abilities;mayfly:Z", opcode = Opcodes.GETFIELD))
    private boolean spectrum$preventFlightToggle(boolean mayFly) {
        return mayFly && spectrum$creativeFlight() == null;
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;onGround()Z", ordinal = 1))
    private boolean spectrum$keepFlyingOnGround(boolean onGround) {
        return onGround && spectrum$creativeFlight() == null;
    }

    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Abilities;getFlyingSpeed()F"))
    private float spectrum$verticalFlightSpeed(float speed) {
        final Flight flight = spectrum$creativeFlight();
        return flight != null ? flight.verticalSpeed() : speed;
    }

    @Unique
    private Flight spectrum$creativeFlight() {
        return ModuleManager.getInstance().active(Flight.class)
                .filter(flight -> flight.controlsCreativeFlight((LocalPlayer) (Object) this)).orElse(null);
    }
}
