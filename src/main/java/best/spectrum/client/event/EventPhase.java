/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

/** Handlers run synchronously in phase order, then in listener registration order. */
public enum EventPhase {
    EARLY,
    NORMAL,
    LATE
}
