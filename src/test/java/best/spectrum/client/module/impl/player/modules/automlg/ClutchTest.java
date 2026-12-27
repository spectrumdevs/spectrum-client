/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.automlg;

import best.spectrum.client.module.setting.DoubleSetting;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClutchTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void ignoresShortFallsAndAlreadySafeLandings() {
        final Vec3 feet = new Vec3(0.5, 5, 0.5);
        final Floor floor = new Floor(Blocks.AIR.defaultBlockState());
        assertNull(Clutch.landing(floor, feet, Vec3.ZERO, 4.01));
        assertEquals(BlockPos.ZERO.above(), Clutch.landing(floor, feet, Vec3.ZERO, 4));
        assertNull(Clutch.landing(new Floor(Blocks.WATER.defaultBlockState()), feet, Vec3.ZERO, 0));
        assertNull(Clutch.landing(new Floor(Blocks.POWDER_SNOW.defaultBlockState()), feet, Vec3.ZERO, 0));
    }

    @Test
    void projectsMomentumAcrossBlockBoundariesAndRequiresRealGround() {
        final Floor floor = new Floor(Blocks.AIR.defaultBlockState());
        final Vec3 velocity = new Vec3(-0.2, -2.7, 0.15);
        assertEquals(new BlockPos(-1, 1, 1), Clutch.landing(floor, new Vec3(0.5, 12, 0.6), velocity, 0));
        assertNull(Clutch.landing(floor, new Vec3(0.5, 50, 0.6), velocity, 0));
    }

    @Test
    void followsThePlacedSupportWhenMomentumProjectsPastIt() {
        final BlockPos cell = new BlockPos(1, 1, 0);
        final BlockPos wall = cell.north();
        final Clutch support = new Clutch(cell, wall, Vec3.atBottomCenterOf(wall), Direction.UP, Items.STONE, 1);
        final Floor floor = new Floor(Blocks.AIR.defaultBlockState(), wall);
        final Vec3 feet = new Vec3(1.07, 2.485, 0.58);
        final Vec3 velocity = new Vec3(0.25, -1.78, 0);
        assertEquals(cell.east(), Clutch.landing(floor, feet, velocity, 0));
        assertEquals(Direction.SOUTH, support.supportFace(floor));
        assertNull(support.supportFace(new Floor(Blocks.AIR.defaultBlockState())));
        assertNull(support.supportFace(new Floor(Blocks.STONE.defaultBlockState(), wall)));
    }

    @Test
    void acceptsReplaceableGroundCoverButLeavesOtherPlantsAlone() {
        final Vec3 feet = new Vec3(0.5, 5, 0.5);
        final Floor grass = new Floor(Blocks.SHORT_GRASS.defaultBlockState());
        final Floor litter = new Floor(Blocks.LEAF_LITTER.defaultBlockState());
        final Floor flower = new Floor(Blocks.DANDELION.defaultBlockState());
        assertEquals(BlockPos.ZERO.above(), Clutch.landing(grass, feet, Vec3.ZERO, 4));
        assertEquals(BlockPos.ZERO.above(), Clutch.landing(litter, feet, Vec3.ZERO, 4));
        assertNull(Clutch.landing(flower, feet, Vec3.ZERO, 4));
    }

    @Test
    void placementRangeUsesTheHitPointAndCanExceedSurvivalReach() {
        final DoubleSetting range = (DoubleSetting) new AutoMLG().groups().stream()
                .flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals("range")).findFirst().orElseThrow();
        final BlockPos cell = BlockPos.ZERO.above();
        final Clutch support = new Clutch(cell, cell.north(), new Vec3(0.5, 1, -0.04), Direction.UP, Items.STONE, 1);
        final Vec3 eye = new Vec3(0.5, 5.493, 0.588);
        assertEquals(4.6D, range.get());
        assertTrue(support.inReach(eye, range.get()));
        range.set(4.5D);
        assertFalse(support.inReach(eye, range.get()));
        range.set(6D);
        assertTrue(support.inReach(eye.add(0, 1.4, 0), range.get()));
        assertFalse(support.inReach(eye.add(0, 1.5, 0), range.get()));
    }

    @Test
    void blockItemsCanHitCoverInTheirOwnCellButNotInTheNextCell() {
        final BlockPos cell = BlockPos.ZERO.above();
        final Vec3 point = Vec3.atCenterOf(cell);
        final BlockHitResult cover = new BlockHitResult(point, Direction.UP, cell, false);
        final Clutch support = new Clutch(cell.south(), cell, point, Direction.UP, Items.STONE, 1);
        final Clutch ladder = new Clutch(cell, cell, point, Direction.SOUTH, Items.LADDER, 0);
        final Clutch snow = new Clutch(cell, cell, point, Direction.UP, Items.POWDER_SNOW_BUCKET, 2);
        final Clutch water = new Clutch(cell, cell, point, Direction.UP, Items.WATER_BUCKET, 3);
        assertTrue(support.matches(cover));
        assertTrue(ladder.matches(cover));
        assertTrue(snow.matches(cover));
        assertFalse(water.matches(cover));
        assertFalse(support.matches(cover.withPosition(cell.south())));
        assertFalse(ladder.matches(cover.withPosition(cell.north())));
        assertTrue(ladder.matches(cover.withPosition(cell.north()).withDirection(Direction.SOUTH)));
    }

    @Test
    void waterAboveCoverCanBeCollectedFromInsideTheSource() {
        final BlockPos cover = BlockPos.ZERO.above();
        final BlockPos source = cover.above();
        final Vec3 point = Vec3.atCenterOf(cover);
        final Clutch plan = new Clutch(cover, source, point, Direction.UP, Items.WATER_BUCKET, 3);
        final BlockHitResult submerged = new BlockHitResult(Vec3.atCenterOf(source), Direction.UP, source, true);
        assertTrue(plan.matches(new BlockHitResult(point, Direction.UP, cover, false)));
        assertFalse(plan.matches(submerged));
        assertTrue(plan.pickup().matches(submerged));
        assertFalse(plan.pickup().matches(submerged.withPosition(cover)));
    }

    @Test
    void pickupMustHitThePlacedSourceAndPlacementMustHitItsSupport() {
        final BlockPos cell = BlockPos.ZERO.above();
        final Vec3 point = Vec3.atBottomCenterOf(cell);
        final Clutch plan = new Clutch(cell, cell, point, Direction.UP, Items.WATER_BUCKET, 3);
        final BlockHitResult floor = new BlockHitResult(point, Direction.UP, cell.below(), false);
        assertTrue(plan.matches(floor));
        assertFalse(plan.matches(floor.withDirection(Direction.NORTH)));
        assertFalse(plan.matches(BlockHitResult.miss(point, Direction.UP, cell.below())));
        final Clutch pickup = plan.pickup();
        assertEquals(3, pickup.slot());
        assertTrue(pickup.matches(floor.withPosition(cell)));
        assertFalse(pickup.matches(floor.withPosition(cell.east())));
        assertFalse(pickup.matches(floor));
    }

    private record Floor(BlockState surface, @Nullable BlockPos wall) implements BlockGetter {
        Floor(BlockState surface) {
            this(surface, null);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            if (pos.equals(wall)) return Blocks.STONE.defaultBlockState();
            return switch (pos.getY()) {
                case 0 -> Blocks.STONE.defaultBlockState();
                case 1 -> surface;
                default -> Blocks.AIR.defaultBlockState();
            };
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }
}
