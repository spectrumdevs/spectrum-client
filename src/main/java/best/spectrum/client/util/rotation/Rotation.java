/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.rotation;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import org.jspecify.annotations.Nullable;

public record Rotation(float yaw, float pitch) {
    public static @Nullable Rotation fromPacket(Packet<?> packet) {
        return switch (packet) {
            case ServerboundMovePlayerPacket move when move.hasRotation() ->
                    new Rotation(move.getYRot(0F), move.getXRot(0F));
            case ServerboundUseItemPacket use -> new Rotation(use.yRot(), use.xRot());
            case ServerboundAcceptTeleportationPacket teleport -> new Rotation(teleport.yRot(), teleport.xRot());
            default -> null;
        };
    }
}
