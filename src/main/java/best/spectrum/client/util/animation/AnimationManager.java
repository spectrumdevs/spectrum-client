/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.animation;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

// Reuse animation keys across frames and remove keys that will no longer be sampled.
public final class AnimationManager {
    public enum Motion {
        STANDARD(150, .2, .75, .3, 1),
        HOVER_COLOR(150, .42, 0, 1, 1),
        REVEAL(200, .2, .75, .3, 1),
        SLIDE(240, .45, 0, .22, 1),
        OVERLAY(200, 0, 0, .58, 1);

        private final long durationNanos;
        private final double x1;
        private final double y1;
        private final double x2;
        private final double y2;

        Motion(long durationMillis, double x1, double y1, double x2, double y2) {
            this.durationNanos = durationMillis * 1_000_000;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
        }

        public long durationNanos() {
            return durationNanos;
        }

        private float ease(double elapsed) {
            // CSS timing curves use elapsed time as the x coordinate, so solve for it first.
            double low = 0;
            double high = 1;
            for (int step = 0; step < 20; step++) {
                double middle = (low + high) / 2;
                if (coordinate(middle, x1, x2) < elapsed) {
                    low = middle;
                } else {
                    high = middle;
                }
            }
            return (float) coordinate((low + high) / 2, y1, y2);
        }

        private static double coordinate(double t, double first, double second) {
            double remaining = 1 - t;
            return 3 * remaining * remaining * t * first
                    + 3 * remaining * t * t * second
                    + t * t * t;
        }
    }

    private final Map<Object, Transition> transitions = new HashMap<>();
    private final LongSupplier clock;
    private long frameNanos;
    private boolean animationsEnabled;

    public AnimationManager() {
        this(System::nanoTime);
    }

    AnimationManager(LongSupplier clock) {
        this.clock = clock;
    }

    public void beginFrame(boolean animationsEnabled) {
        frameNanos = clock.getAsLong();
        if (this.animationsEnabled && !animationsEnabled) {
            for (Transition transition : transitions.values()) {
                transition.from = transition.target;
            }
        }
        this.animationsEnabled = animationsEnabled;
    }

    public float animate(Object key, boolean target, Motion motion) {
        return animate(key, target, motion, target ? 1f : 0f);
    }

    public float animate(Object key, boolean target, Motion motion, float initial) {
        return animate(key, target ? 1f : 0f, motion, Math.clamp(initial, 0f, 1f));
    }

    public float animate(Object key, float target, Motion motion) {
        return animate(key, target, motion, target);
    }

    private float animate(Object key, float destination, Motion motion, float initial) {
        Transition transition = transitions.get(key);
        if (transition == null) {
            float start = animationsEnabled ? initial : destination;
            transitions.put(key, new Transition(start, destination, frameNanos, motion));
            return start;
        }
        if (!animationsEnabled) {
            transition.target = destination;
            transition.from = destination;
            return destination;
        }

        float current = transition.sample(frameNanos);
        if (transition.target != destination) {
            transition.from = current;
            transition.target = destination;
            transition.startNanos = frameNanos;
            transition.motion = motion;
        }
        return current;
    }

    public void remove(Object key) {
        transitions.remove(key);
    }

    public void clear() {
        transitions.clear();
    }

    private static final class Transition {
        private float from;
        private float target;
        private long startNanos;
        private Motion motion;

        private Transition(float from, float target, long startNanos, Motion motion) {
            this.from = from;
            this.target = target;
            this.startNanos = startNanos;
            this.motion = motion;
        }

        private float sample(long nowNanos) {
            if (from == target) {
                return target;
            }
            long elapsed = nowNanos - startNanos;
            if (elapsed >= motion.durationNanos) {
                from = target;
                return target;
            }
            if (elapsed <= 0) {
                return from;
            }
            return from + (target - from) * motion.ease(elapsed / (double) motion.durationNanos);
        }
    }
}
