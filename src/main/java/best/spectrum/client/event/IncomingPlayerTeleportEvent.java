/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;

/** A player position packet before it is handled on the client thread. */
public final class IncomingPlayerTeleportEvent implements ICancellable {
    private final ClientboundPlayerPositionPacket packet;
    private boolean cancelled;

    public IncomingPlayerTeleportEvent(ClientboundPlayerPositionPacket packet) {
        this.packet = packet;
    }

    public ClientboundPlayerPositionPacket packet() {
        return packet;
    }

    @Override
    public void cancel() {
        cancelled = true;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }
}
