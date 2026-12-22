/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

/** Cancelling skips vanilla travel for this step. */
public final class PlayerTravelEvent implements ICancellable {
    private final LocalPlayer player;
    private final Vec3 input;
    private boolean cancelled;

    public PlayerTravelEvent(LocalPlayer player, Vec3 input) {
        this.player = player;
        this.input = input;
    }

    public LocalPlayer player() {
        return player;
    }

    public Vec3 input() {
        return input;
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
