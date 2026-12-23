/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.PlacementRequestEvent.Request;
import best.spectrum.client.event.PlacementRequestEvent.Turn;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.PlacementManager.Aim;
import best.spectrum.client.util.rotation.Rotation;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class PlacementManagerTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void placementOwnershipIsSettledBeforeRequestingATurn() {
        final Placement block = new Placement(BlockPos.ZERO, Vec3.ZERO, Direction.UP, Items.STONE, 2);
        final Request first = new Request(new Module("One", "") {}, block, 4.5, Mode.NORMAL, true,
                Turn.instant(Aim.SILENT, 1), player -> block);
        final Request second = new Request(new Module("Two", "") {}, block, 4.6, Mode.SILENT, true,
                Turn.instant(Aim.NONE, 2), player -> null);
        final PlacementRequestEvent requests = new PlacementRequestEvent(null);
        requests.request(first);
        requests.request(second);
        requests.request(first);
        assertSame(second, requests.winner());
    }

    @Test
    void turnsAcrossTheYawBoundaryUsingOneAngularLimit() {
        final Rotation start = new Rotation(177, 0);
        final Rotation target = new Rotation(-177, 8);
        assertEquals(new Rotation(180, 4), PlacementManager.step(start, target, 5));
        assertEquals(target, PlacementManager.step(start, target, 10));
    }

    @Test
    void postMovementUpdatesCannotSpendTheTurnLimitTwice() {
        final Rotation start = new Rotation(170, 10);
        assertEquals(new Rotation(-160, 10), PlacementManager.adjustPitch(start, -160, 85, 30));
        assertEquals(new Rotation(-172, 34), PlacementManager.adjustPitch(start, -172, 85, 30));
        assertEquals(new Rotation(170, -20), PlacementManager.adjustPitch(start, 170, -85, 30));
    }
}
