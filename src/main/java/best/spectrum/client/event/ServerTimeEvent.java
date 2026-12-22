/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

/** Emitted on the client thread after applying a server game-time synchronization. */
public record ServerTimeEvent(long gameTime) {
}
