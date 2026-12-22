/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util;

import java.util.Locale;

public final class ServerTickRate {
    private static final long MIN_TIMEOUT = 10_000_000_000L;
    private long lastTime;
    private long lastNanos;
    private long timeout = MIN_TIMEOUT;
    private double estimate;
    private String display = "--";

    public void reset() {
        lastNanos = 0;
        timeout = MIN_TIMEOUT;
        estimate = 0;
        display = "--";
    }

    public void sample(long gameTime, long now, float target) {
        final long elapsed = now - lastNanos;
        final long ticks = gameTime - lastTime;
        if (lastNanos == 0 || elapsed <= 0 || ticks <= 0) {
            reset();
        } else {
            // Game-time deltas account for missed updates. Smooth packet jitter before capping at the server target.
            final double measured = ticks * 1_000_000_000.0 / elapsed;
            estimate = Math.min(target, estimate == 0 || elapsed > timeout
                    ? measured : estimate + (measured - estimate) * 0.25);
            // Time sync is tick-based. A slow server can legitimately take over ten seconds between packets.
            timeout = Math.max(MIN_TIMEOUT, 2 * elapsed);
            display = String.format(Locale.ROOT, "%.1f", estimate);
        }
        lastTime = gameTime;
        lastNanos = now;
    }

    public String display() {
        return lastNanos != 0 && System.nanoTime() - lastNanos > timeout ? "0" : display;
    }
}
