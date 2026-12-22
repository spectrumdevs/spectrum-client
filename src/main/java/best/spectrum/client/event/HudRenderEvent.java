/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Fires above in-game screens only when F1 leaves the vanilla HUD visible. */
public record HudRenderEvent(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
}
