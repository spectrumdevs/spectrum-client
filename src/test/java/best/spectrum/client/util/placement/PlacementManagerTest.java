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
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementManagerTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void offhandPlacementDoesNotActivateAnItemInTheMainHand() {
        assertTrue(PlacementManager.passive(new ItemStack(Items.STICK)));
        assertTrue(PlacementManager.passive(new ItemStack(Items.DIAMOND_SWORD)));
        assertTrue(PlacementManager.passive(new ItemStack(Items.DIAMOND_PICKAXE)));
        assertFalse(PlacementManager.passive(new ItemStack(Items.STONE)));
        assertFalse(PlacementManager.passive(new ItemStack(Items.SHIELD)));
        assertFalse(PlacementManager.passive(new ItemStack(Items.GOLDEN_APPLE)));
        assertFalse(PlacementManager.passive(new ItemStack(Items.WATER_BUCKET)));
        assertFalse(PlacementManager.passive(new ItemStack(Items.ENDER_PEARL)));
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
    void onlyStandaloneSilentPlacementsShareThisTicksMovementLook() {
        final Module owner = new Module("Block", "") {};
        final Placement block = new Placement(BlockPos.ZERO, Vec3.ZERO, Direction.UP, Items.STONE, 2);
        final Turn turn = Turn.instant(Aim.SILENT, 1);
        assertTrue(new Request(owner, block, 4.5, Mode.NORMAL, true, turn, null).usesCurrentAim());
        assertFalse(new Request(owner, block, 4.6, Mode.NORMAL, true, turn, player -> block).usesCurrentAim());
        assertFalse(new Request(owner, block, 4.5, Mode.NONE, true, Turn.instant(Aim.NONE, 1), null).usesCurrentAim());
    }

    @Test
    void placementAllowsOnlyTheMovementThatVanillaOmits() {
        assertFalse(PlacementManager.positionMatches(null, Vec3.ZERO));
        assertTrue(PlacementManager.positionMatches(Vec3.ZERO, new Vec3(0, 0, 2.0E-4)));
        assertFalse(PlacementManager.positionMatches(Vec3.ZERO, new Vec3(2.0E-4, 0, 2.0E-4)));
    }

    @Test
    void lookAheadStopsAsSoonAsTheCurrentEyeCanSeeTheFace() {
        final Vec3 nextEye = new Vec3(1.3, 3.8, 0.8);
        final Vec3 point = new Vec3(1, 0.5, 0.5);
        final Placement direct = new Placement(BlockPos.ZERO.east(), point, Direction.EAST, Items.STONE, 2);
        final Placement planned = new Placement(BlockPos.ZERO.east(), point, Direction.EAST, Items.STONE, 2, nextEye);
        final Vec3 visible = new Vec3(1.1, 3.8, 0.5);
        assertEquals(direct.rotation(nextEye, 0), planned.rotation(new Vec3(0.9, 3.8, 0.5), 0));
        assertEquals(direct.rotation(visible, 0), planned.rotation(visible, 0));
    }

    @Test
    void turnsAcrossTheYawBoundaryUsingOneAngularLimit() {
        final Rotation start = new Rotation(177, 0);
        final Rotation target = new Rotation(-177, 8);
        assertEquals(new Rotation(180, 4), PlacementManager.step(start, target, 5));
        assertEquals(new Rotation(183, 8), PlacementManager.step(start, target, 10));
        assertEquals(new Rotation(-183, 0), PlacementManager.step(target, start, 10));
        final Rotation south = new Rotation(180, 80);
        assertEquals(south, PlacementManager.step(south, new Rotation(-180, 80), 90));
    }

    @Test
    void movingDiagonallyKeepsTheRayOnTheSideAtTheYawUsedForMovement() {
        final Placement block = new Placement(BlockPos.ZERO.east(), new Vec3(1, 0.5, 0.5),
                Direction.EAST, Items.STONE, 2);
        final Vec3 eye = new Vec3(1.3, 3.8, 0.8);
        final float yaw = 90;
        final Vec3 ray = Entity.calculateViewVector(block.pitchAtYaw(eye, yaw), yaw);
        final Vec3 hit = eye.add(ray.scale((1 - eye.x) / ray.x));
        assertEquals(0.5, hit.y, 0.005);
        assertEquals(0.8, hit.z, 0.005);
    }

    @Test
    void postMovementUpdatesCannotSpendTheTurnLimitTwice() {
        final Rotation start = new Rotation(170, 10);
        assertEquals(new Rotation(-160, 10), PlacementManager.adjustPitch(start, -160, 85, 30));
        assertEquals(new Rotation(-172, 34), PlacementManager.adjustPitch(start, -172, 85, 30));
        assertEquals(new Rotation(170, -20), PlacementManager.adjustPitch(start, 170, -85, 30));
    }
}
