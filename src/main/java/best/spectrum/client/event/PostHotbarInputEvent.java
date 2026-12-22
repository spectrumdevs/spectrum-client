/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;

import java.util.function.Consumer;

/** After hotbar selection, or before the renderer ticks when a screen handles input. */
public record PostHotbarInputEvent(Minecraft minecraft, Consumer<EntityHitResult> startAttack) {
}
