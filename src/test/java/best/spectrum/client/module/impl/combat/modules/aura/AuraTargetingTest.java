/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuraTargetingTest {
    private static final AABB PLAYER = new AABB(-0.3, -1.62, 2.2, 0.3, 0.18, 2.8);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void wallsAreOptInAndHaveIndependentReach() {
        final AuraSettings settings = new AuraSettings();
        assertFalse(settings.walls.get());
        assertFalse(settings.wallRange.isVisible());
        assertEquals(0D, settings.wallReach());
        settings.walls.set(true);
        assertTrue(settings.wallRange.isVisible());
        assertEquals(3D, settings.wallReach());
        settings.wallRange.set(2.5D);
        settings.attackRange.set(1.5D);
        assertEquals(2.5D, settings.wallReach());
        settings.walls.set(false);
        assertEquals(0D, settings.wallReach());
        assertEquals(1.5D, settings.attackRange.get());
    }

    @Test
    void findsAnOffCenterOnePixelSquareOpening() {
        final double pixel = 1D / 16;
        final double x = 0.04;
        final double y = -0.18;
        final Vec3 hit = find(PLAYER,
                new AABB(-1, -1, 1, x, 1, 1 + pixel),
                new AABB(x + pixel, -1, 1, 1, 1, 1 + pixel),
                new AABB(-1, -1, 1, 1, y, 1 + pixel),
                new AABB(-1, y + pixel, 1, 1, 1, 1 + pixel));
        assertNotNull(hit);
        assertTrue(hit.x / hit.z > x && hit.x / hit.z < x + pixel);
        assertTrue(hit.y / hit.z > y && hit.y / hit.z < y + pixel);
    }

    @Test
    void findsTheLastFiveThousandthsOfABlockAroundACorner() {
        final AABB target = PLAYER.move(0.585, 0, 0);
        final Vec3 hit = find(target, new AABB(-0.8, -2, 0.5, 0.2, 2, 1.5));
        assertNotNull(hit);
        assertTrue(hit.x > 0.88 && hit.x <= target.maxX);
    }

    @Test
    void adjacentBoxesLeaveNoGapInEitherDirection() {
        for (final int sign : new int[]{-1, 1}) {
            final AABB target = new AABB(sign * 2.2, -1.62, -0.3, sign * 2.8, 0.18, 0.3);
            assertNull(find(target, new AABB(sign, -1, -1, sign * 1.5, -0.1, 1),
                    new AABB(sign, -0.1, -1, sign * 1.5, 1, 1)));
        }
    }

    @Test
    void selectsAReachablePointWhenOnlyTheMiddleOfAFaceIsInRange() {
        final Vec3 hit = find(PLAYER.move(0, 0, 0.799));
        assertNotNull(hit);
        assertTrue(hit.length() <= 3);
    }

    private static @Nullable Vec3 find(AABB target, AABB... obstacles) {
        final AuraVisibility visibility = new AuraVisibility(target);
        for (int i = 0; i < 24; i++) {
            final Vec3 point = visibility.next(3);
            if (point == null) return null;
            final Vec2 angles = point.rotation();
            final Vec3 end = Entity.calculateViewVector(angles.x, angles.y).scale(3);
            final Vec3 contact = target.clip(Vec3.ZERO, end).orElse(null);
            if (contact == null) continue;
            AABB first = null;
            double distance = contact.lengthSqr();
            for (final AABB obstacle : obstacles) {
                final Vec3 hit = obstacle.clip(Vec3.ZERO, end).orElse(null);
                if (hit != null && hit.lengthSqr() <= distance) {
                    first = obstacle;
                    distance = hit.lengthSqr();
                }
            }
            if (first == null) return contact;
            visibility.exclude(first);
        }
        throw new AssertionError("Visibility search did not converge");
    }
}
