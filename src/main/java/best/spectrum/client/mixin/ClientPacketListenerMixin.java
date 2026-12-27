/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EntityDamageEvent;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.IncomingPlayerTeleportEvent;
import best.spectrum.client.event.IncomingVelocityEvent;
import best.spectrum.client.event.PlayerAbilitiesUpdatedEvent;
import best.spectrum.client.event.ServerTimeEvent;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.backtrack.Backtrack;
import best.spectrum.client.util.rotation.RotationManager;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerMixin {
    // Intercept on the client thread before vanilla changes the entity or its delta codec.
    @Inject(method = {"handleMoveEntity", "handleEntityPositionSync", "handleTeleportEntity",
            "handleRemoveEntities", "handleRespawn", "handleMovePlayer", "handleExplosion",
            "handleSetEntityMotion", "handleAddEntityMotion", "handleSetHealth", "handleEntityEvent",
            "handleDamageEvent", "handleHurtAnimation"}, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread("
                    + "Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;"
                    + "Lnet/minecraft/network/PacketProcessor;)V"), cancellable = true, require = 13, order = 900)
    private void spectrum$backtrack(@Coerce Packet<ClientGamePacketListener> packet, CallbackInfo callback) {
        final Backtrack backtrack = ModuleManager.getInstance().active(Backtrack.class).orElse(null);
        if (backtrack != null && backtrack.receive((ClientPacketListener) (Object) this, packet)) {
            callback.cancel();
        }
    }

    @Inject(method = "handlePlayerAbilities", at = @At("TAIL"))
    private void spectrum$playerAbilitiesUpdated(CallbackInfo callback) {
        EventManager.getInstance().post(new PlayerAbilitiesUpdatedEvent(Minecraft.getInstance().player));
    }

    @Inject(method = "handleSetTime", at = @At("TAIL"))
    private void spectrum$serverTime(ClientboundSetTimePacket packet, CallbackInfo callback) {
        EventManager.getInstance().post(new ServerTimeEvent(packet.gameTime()));
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread("
                    + "Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;"
                    + "Lnet/minecraft/network/PacketProcessor;)V"), cancellable = true)
    private void spectrum$incomingTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        IncomingPlayerTeleportEvent event = new IncomingPlayerTeleportEvent(packet);
        EventManager.getInstance().post(event);
        if (event.isCancelled()) {
            callback.cancel();
        } else {
            RotationManager.getInstance().reset();
        }
    }

    @Inject(method = {"handleRotatePlayer", "handleRespawn"}, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread("
                    + "Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;"
                    + "Lnet/minecraft/network/PacketProcessor;)V"), require = 2)
    private void spectrum$resetRotation(CallbackInfo callback) {
        RotationManager.getInstance().reset();
    }

    @Inject(method = "handleLookAt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;lookAt("
                    + "Lnet/minecraft/commands/arguments/EntityAnchorArgument$Anchor;Lnet/minecraft/world/phys/Vec3;)V"))
    private void spectrum$resetLookAt(CallbackInfo callback) {
        RotationManager.getInstance().reset();
    }

    @WrapOperation(method = "handleSetEntityMotion", at = @At(
            value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpMotion(Lnet/minecraft/world/phys/Vec3;)V"
    ))
    private void spectrum$setVelocity(Entity entity, Vec3 velocity, Operation<Void> original) {
        original.call(entity, spectrum$incomingVelocity(entity, velocity, false));
    }

    @WrapOperation(method = "handleAddEntityMotion", at = @At(
            value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpMotion(Lnet/minecraft/world/phys/Vec3;)V"
    ))
    private void spectrum$addVelocity(Entity entity, Vec3 velocity, Operation<Void> original) {
        if (entity == Minecraft.getInstance().player) {
            Vec3 current = entity.getDeltaMovement();
            velocity = current.add(spectrum$incomingVelocity(entity, velocity.subtract(current), true));
        }
        original.call(entity, velocity);
    }

    private Vec3 spectrum$incomingVelocity(Entity entity, Vec3 velocity, boolean additive) {
        if (entity != Minecraft.getInstance().player || !(entity instanceof LocalPlayer player)) {
            return velocity;
        }
        IncomingVelocityEvent event = new IncomingVelocityEvent(player, velocity, additive);
        EventManager.getInstance().post(event);
        return event.velocity();
    }

    @WrapOperation(method = "handleDamageEvent", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;handleDamageEvent(Lnet/minecraft/world/damagesource/DamageSource;)V"
    ))
    private void spectrum$entityDamage(Entity target, DamageSource source, Operation<Void> original) {
        original.call(target, source);
        EventManager.getInstance().post(new EntityDamageEvent(target, source));
    }

    @WrapOperation(method = "handleMovePlayer", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;setValuesFromPositionPacket("
                    + "Lnet/minecraft/world/entity/PositionMoveRotation;Ljava/util/Set;Lnet/minecraft/world/entity/Entity;Z)Z"
    ))
    private boolean spectrum$captureTeleport(PositionMoveRotation change, Set<Relative> relatives, Entity entity,
                                             boolean interpolate, Operation<Boolean> original,
                                             @Share("teleport") LocalRef<TeleportEvent> teleport) {
        Vec3 previous = entity.position();
        boolean result = original.call(change, relatives, entity, interpolate);
        if (entity instanceof LocalPlayer player) {
            teleport.set(new TeleportEvent(player, previous, entity.position()));
        }
        return result;
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void spectrum$postTeleport(CallbackInfo callback, @Share("teleport") LocalRef<TeleportEvent> teleport) {
        TeleportEvent event = teleport.get();
        if (event != null) {
            EventManager.getInstance().post(event);
        }
    }
}
