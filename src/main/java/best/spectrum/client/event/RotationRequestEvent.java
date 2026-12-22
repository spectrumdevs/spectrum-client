/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import best.spectrum.client.module.Module;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationMode;
import net.minecraft.client.player.LocalPlayer;
import org.jspecify.annotations.Nullable;

/** Requests apply only to this tick. The previous owner wins equal priority, then dispatch order. */
public final class RotationRequestEvent {
    public record Request(Module owner, Rotation rotation, RotationMode mode, int priority,
                          boolean movementFix, boolean lockMouse) {
    }

    private final LocalPlayer player;
    private final @Nullable Module previousOwner;
    private @Nullable Request winner;
    private boolean preserveMovementInput;

    public RotationRequestEvent(LocalPlayer player, @Nullable Module previousOwner) {
        this.player = player;
        this.previousOwner = previousOwner;
    }

    public LocalPlayer player() {
        return player;
    }

    /** Keep camera-relative input even if the winning request asks for movement correction. */
    public void preserveMovementInput() {
        preserveMovementInput = true;
        if (winner != null && winner.movementFix()) {
            winner = new Request(winner.owner(), winner.rotation(), winner.mode(), winner.priority(),
                    false, winner.lockMouse());
        }
    }

    public void request(Module owner, Rotation rotation, RotationMode mode, int priority,
                        boolean movementFix, boolean lockMouse) {
        if (winner == null || priority > winner.priority()
                || priority == winner.priority() && owner == previousOwner) {
            winner = new Request(owner, rotation, mode, priority, movementFix && !preserveMovementInput, lockMouse);
        }
    }

    public @Nullable Request winner() {
        return winner;
    }
}
