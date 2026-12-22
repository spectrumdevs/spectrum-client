/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** Listeners may adjust the extracted third-person pose before it is rendered. */
public record LocalPlayerPoseEvent(AvatarRenderState state) {
}
