/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

/** A movement packet submitted to the current client connection, dispatched on the client thread. */
public record MovementPacketSentEvent(ServerboundMovePlayerPacket packet) {
}
