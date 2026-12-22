/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
abstract class ConnectionMixin {
    @Inject(method = "sendPacket", at = @At("RETURN"))
    private void spectrum$movementPacketSent(Packet<?> packet, ChannelFutureListener listener, boolean flush,
                                             CallbackInfo callback) {
        final Rotation rotation = Rotation.fromPacket(packet);
        if (rotation == null && !(packet instanceof ServerboundMovePlayerPacket)) return;

        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return;

        final Connection connection = (Connection) (Object) this;
        // Packet listeners and module state are owned by the client thread.
        final Runnable dispatch = () -> {
            final ClientPacketListener current = minecraft.getConnection();
            if (current != null && current.getConnection() == connection && minecraft.player != null) {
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
