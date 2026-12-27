/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.Placement;
import best.spectrum.client.util.placement.PlacementManager.Aim;
import net.minecraft.client.player.LocalPlayer;
import org.jspecify.annotations.Nullable;

import java.util.function.Function;

public final class PlacementRequestEvent {
    public record Turn(Aim aim, int priority, boolean movementFix, double speed, int holdTicks) {
        public static Turn instant(Aim aim, int priority) {
            return new Turn(aim, priority, true, 360, 0);
        }
    }

    /** A follow-up reserves this tick's turn for the next click. Otherwise the click and movement share one look. */
    public record Request(Module owner, Placement placement, double range, Mode swap, boolean swapBack, Turn turn,
                          @Nullable Function<LocalPlayer, @Nullable Placement> followUp) {
        public boolean usesCurrentAim() {
            return turn.aim() == Aim.SILENT && followUp == null;
        }
    }

    private final LocalPlayer player;
    private @Nullable Request winner;

    public PlacementRequestEvent(LocalPlayer player) {
        this.player = player;
    }

    public LocalPlayer player() {
        return player;
    }

    public void request(Request request) {
        if (winner == null || request.turn().priority() > winner.turn().priority()) {
            winner = request;
        }
    }

    public @Nullable Request winner() {
        return winner;
    }
}
