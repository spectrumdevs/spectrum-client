/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.player.LocalPlayer;

/** Vanilla has applied the server's ability flags and speeds to the player. */
public record PlayerAbilitiesUpdatedEvent(LocalPlayer player) {
}
