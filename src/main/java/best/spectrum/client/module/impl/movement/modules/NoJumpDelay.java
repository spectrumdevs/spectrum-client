/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.module.Module;
import net.minecraft.client.player.LocalPlayer;

public final class NoJumpDelay extends Module {
    public NoJumpDelay() {
        super("NoJumpDelay", "Remove the cooldown between jumps");
    }

    @Subscribe
    private void onTick(TickEvent.Pre event) {
        final LocalPlayer player = event.minecraft().player;
        if (player != null) {
            player.noJumpDelay = 0;
        }
    }
}
