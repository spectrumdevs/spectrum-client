/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Ignores F1. Choose one layer to draw behind or in front of Minecraft screens. */
public record InGameOverlayRenderEvent(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, Layer layer) {
    public enum Layer {
        BEHIND_SCREEN, ABOVE_SCREEN
    }
}
