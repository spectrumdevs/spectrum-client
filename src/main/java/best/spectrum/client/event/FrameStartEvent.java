/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.Minecraft;

/** Before world and GUI extraction, including frames on the title screen. */
public record FrameStartEvent(Minecraft client) {
}
