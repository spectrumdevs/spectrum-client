/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.alt.HypixelBan;
import best.spectrum.client.config.AltAccounts;
import best.spectrum.client.config.ProxyManager;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.backtrack.Backtrack;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.ClientboundPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.ServerConnectionDetails;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.handshake.ClientIntent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

@Mixin(Connection.class)
abstract class ConnectionMixin {
    @Unique private volatile UUID spectrum$hypixelProfile;

    @ModifyArg(method = "connect", at = @At(value = "INVOKE",
            target = "Lio/netty/bootstrap/Bootstrap;handler(Lio/netty/channel/ChannelHandler;)Lio/netty/bootstrap/AbstractBootstrap;"))
    private static ChannelHandler spectrum$routeConnection(ChannelHandler vanilla) {
        return ProxyManager.getInstance().wrap(vanilla);
    }

    @Inject(method = "initiateServerboundConnection", at = @At("HEAD"))
    private void spectrum$captureAccount(ServerConnectionDetails server, ProtocolInfo<?> outbound,
                                         ProtocolInfo<?> inbound, ClientboundPacketListener listener,
                                         ClientIntent intent, CallbackInfo callback) {
        if (intent == ClientIntent.STATUS || !HypixelBan.isHypixel(server.host())) return;

        final UUID profile = Minecraft.getInstance().getUser().getProfileId();
        if (AltAccounts.getInstance().canRecordBan(profile)) {
            spectrum$hypixelProfile = profile;
        }
    }

    @Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
    private void spectrum$recordBan(DisconnectionDetails details, CallbackInfo callback) {
        final UUID profile = spectrum$hypixelProfile;
        if (profile == null) return;

        HypixelBan.parse(details.reason().getString(), Instant.now().getEpochSecond()).ifPresent(ban -> {
            try {
                AltAccounts.getInstance().recordBan(profile, ban.unbanAtEpochSeconds());
            } catch (IOException ignored) {
                // A failed status update must never interrupt disconnect handling.
            }
        });
    }

    @Inject(method = "sendPacket", at = @At("RETURN"))
    private void spectrum$packetSent(Packet<?> packet, ChannelFutureListener listener, boolean flush,
                                     CallbackInfo callback) {
        final Rotation rotation = Rotation.fromPacket(packet);
        if (rotation == null && !(packet instanceof ServerboundMovePlayerPacket)
                && !(packet instanceof ServerboundAttackPacket)) return;

        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return;

        final Connection connection = (Connection) (Object) this;
        // Packet listeners and module state are owned by the client thread.
        final Runnable dispatch = () -> {
            final ClientPacketListener current = minecraft.getConnection();
            if (current != null && current.getConnection() == connection && minecraft.player != null) {
                if (packet instanceof ServerboundAttackPacket attack) {
                    ModuleManager.getInstance().active(Backtrack.class).ifPresent(backtrack ->
                            backtrack.noteAttack(minecraft.player.level().getEntity(attack.entityId())));
                    return;
                }
                RotationManager.getInstance().trackSentRotation(minecraft.player, rotation);
                if (packet instanceof ServerboundMovePlayerPacket movement) {
                    EventManager.getInstance().post(new MovementPacketSentEvent(movement));
                }
            }
        };
        if (minecraft.isSameThread()) {
            dispatch.run();
        } else {
            minecraft.execute(dispatch);
        }
    }
}
