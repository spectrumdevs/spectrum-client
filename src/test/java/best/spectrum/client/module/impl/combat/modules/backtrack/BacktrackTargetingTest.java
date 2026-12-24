/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.inBand;
import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.sample;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BacktrackTargetingTest {
    @Test
    void distanceBandIncludesBothEndpointsEvenWhenReversed() {
        assertTrue(inBand(1, 1, 4));
        assertTrue(inBand(4, 4, 1));
        assertTrue(inBand(3, 3, 3));
        assertFalse(inBand(0.999, 4, 1));
        assertFalse(inBand(4.001, 1, 4));
    }

    @Test
    void wallCheckSamplesNearestPointCenterAndAllEightInsetCorners() {
        final AABB box = new AABB(1, 0, -2, 3, 4, 2);
        final Vec3 eye = new Vec3(0, 1.6, 3);
        assertEquals(new Vec3(1, 1.6, 2), sample(box, eye, 0));
        assertEquals(box.getCenter(), sample(box, eye, 1));

        final Set<Vec3> corners = new HashSet<>();
        for (int i = 2; i < 10; i++) {
            final Vec3 point = sample(box, eye, i);
            assertEquals(0.99, Math.abs(point.x - 2), 1.0E-9);
            assertEquals(1.98, Math.abs(point.y - 2), 1.0E-9);
            assertEquals(1.98, Math.abs(point.z), 1.0E-9);
            corners.add(point);
        }
        assertEquals(8, corners.size());
    }
}
