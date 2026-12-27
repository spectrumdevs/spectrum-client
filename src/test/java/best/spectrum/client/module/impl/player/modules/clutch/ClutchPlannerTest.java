/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.clutch;

import best.spectrum.client.module.impl.player.modules.clutch.ClutchPlanner.Motion;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClutchPlannerTest {
    private static final Vec3 FALLING = new Vec3(0, -0.08, 0);
    private final World world = new World();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void prefersTheMainHandThenTheOffhandBeforeSwitchingSlots() {
        final Inventory inventory = new Inventory(null, new EntityEquipment());
        inventory.setSelectedSlot(3);
        inventory.setItem(4, new ItemStack(Items.STONE));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.COBBLESTONE));
        for (final Mode mode : Mode.values()) {
            inventory.setItem(3, new ItemStack(Items.DIRT));
            assertEquals(3, Clutch.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, true));

            inventory.setItem(3, ItemStack.EMPTY);
            assertEquals(Inventory.SLOT_OFFHAND,
                    Clutch.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, true));
            assertEquals(mode == Mode.NONE ? Inventory.NOT_FOUND_INDEX : 4,
                    Clutch.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, false));
            assertEquals(3, inventory.getSelectedSlot());
            assertTrue(inventory.getItem(Inventory.SLOT_OFFHAND).is(Items.COBBLESTONE));
        }
    }

    @Test
    void selectsStableFullBlocks() {
        assertTrue(Clutch.catchBlock(Items.STONE, world, BlockPos.ZERO));
        assertFalse(Clutch.catchBlock(Items.STONE_SLAB, world, BlockPos.ZERO));
        assertFalse(Clutch.catchBlock(Items.SAND, world, BlockPos.ZERO));
    }

    @Test
    void aimsAtRealSlabFacesFromEverySide() {
        final BlockPos slab = new BlockPos(-5, -12, -9);
        world.blocks.put(slab, Blocks.STONE_SLAB.defaultBlockState());
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final Vec3 feet = Vec3.atCenterOf(slab.relative(side)).add(0, 1, 0);
            final BlockHitResult hit = planner(feet, 0, true, 0).find(FALLING, false, 0.08, 0);
            assertNotNull(hit);
            assertEquals(slab, hit.getBlockPos());
            assertEquals(side, hit.getDirection());
            assertTrue(hit.getLocation().y < slab.getY() + 0.5);
        }
    }

    @Test
    void minimumDropIsStrictAndVoidUsesEveryOverlappingColumn() {
        final Vec3 feet = new Vec3(0, 1, 0);
        world.blocks.put(new BlockPos(-2, 0, -1), Blocks.STONE.defaultBlockState());
        final BlockPos ground = new BlockPos(0, -4, 0);
        world.blocks.put(ground, Blocks.STONE.defaultBlockState());
        assertNull(planner(feet, 0, false, 4).find(FALLING, false, 0.08, 0));
        assertNotNull(planner(feet, 0, false, 3.9).find(FALLING, false, 0.08, 0));

        world.blocks.remove(ground);
        final ClutchPlanner voidCatch = planner(feet, 0, true, 0);
        final BlockPos bottom = new BlockPos(0, world.getMinY(), -1);
        world.blocks.put(bottom, Blocks.STONE_SLAB.defaultBlockState());
        assertNull(voidCatch.find(FALLING, false, 0.08, 0));
        world.blocks.put(bottom, Blocks.SHORT_GRASS.defaultBlockState());
        assertNotNull(voidCatch.find(FALLING, false, 0.08, 0));
    }

    @Test
    void budgetIncludesTheFirstClickAndEachExtraDelay() {
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final Vec3 feet = new Vec3(3.5, 2, 0.5);
        final ClutchPlanner planner = planner(feet, 0, false, 0);
        assertNull(planner(feet, 2, false, 0).find(FALLING, false, 0.08, 0));
        assertNull(planner.find(FALLING, false, 0.08, 3));
        for (int x = 0; x < 3; x++) {
            final BlockHitResult hit = planner.find(FALLING, false, 0.08, 0);
            assertNotNull(hit);
            assertEquals(BlockPos.ZERO.east(x), hit.getBlockPos());
            assertEquals(Direction.EAST, hit.getDirection());
            world.blocks.put(hit.getBlockPos().east(), Blocks.STONE.defaultBlockState());
        }
        assertNull(planner.find(FALLING, false, 0.08, 0));
    }

    @Test
    void prefersThreeSideClicksToBuildingAnExtraLayerAboveTheAnchor() {
        final Vec3 feet = new Vec3(3.5, 3, 0.5);
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final BlockHitResult hit = planner(feet, 0, false, 0).find(FALLING, false, 0.08, 0);
        assertNotNull(hit);
        assertEquals(Direction.EAST, hit.getDirection());
        final Vec3 eye = feet.add(0, 1.62, 0);
        assertTrue(eye.closerThan(hit.getLocation(), 4.5));
        assertTrue(hit.getLocation().y > 0.5 && hit.getLocation().y < 1);
    }

    @Test
    void risingKnockbackCanStartAChainToALandingBeyondReach() {
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final ClutchPlanner planner = planner(new Vec3(1.25, 1, 0.5), 0, true, 0);
        final BlockHitResult hit = planner.find(new Vec3(0.8, 0.4, 0), false, 0.08, 0);
        assertNotNull(hit);
        assertEquals(Direction.EAST, hit.getDirection());
        assertNull(planner.find(new Vec3(0, 0.4, 0), false, 0.08, 0));
    }

    @Test
    void beginsTurningWhenHeldMovementWillExposeTheLeadingFace() {
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final Vec3 feet = new Vec3(0.9, 1, 0.5);
        final ClutchPlanner stopped = planner(feet, 0, false, 0);
        assertNull(stopped.find(FALLING, true, 0.08, 0));

        final Vec3 ground = new Vec3(0.1274, 0, 0);
        final Motion running = new Motion(1, ground, new Vec3(0.02548, 0, 0), stopped.eye().add(ground));
        final ClutchPlanner moving = new ClutchPlanner(world, stopped.eye(), stopped.body(), 4.5, 0, false, 0, running);
        final BlockHitResult hit = moving.find(FALLING, true, 0.08, 0);
        assertNotNull(hit);
        assertEquals(BlockPos.ZERO, hit.getBlockPos());
        assertEquals(Direction.EAST, hit.getDirection());

        world.blocks.put(BlockPos.ZERO.east(), Blocks.STONE.defaultBlockState());
        assertNull(moving.find(FALLING, true, 0.08, 0));
    }

    @Test
    void extendsTheRunwayAtTakeoffHeightDuringASprintJump() {
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final ClutchPlanner apex = planner(new Vec3(2.12, 2.166, 0.5), 0, false, 0);
        final Vec3 velocity = new Vec3(0.245, 0.083, 0);
        final Motion jumping = new Motion(1, new Vec3(0.1274, 0, 0), new Vec3(0.02, 0, 0),
                apex.eye().add(velocity));
        final ClutchPlanner planner = new ClutchPlanner(world, apex.eye(), apex.body(), 4.5, 0, false, 0, jumping);
        final BlockHitResult hit = planner.find(velocity, false, 0.08, 0);
        assertNotNull(hit);
        assertEquals(BlockPos.ZERO, hit.getBlockPos());
        assertEquals(Direction.EAST, hit.getDirection());
    }

    @Test
    void waitsForTheFrontFaceInsteadOfWideningADiagonalBridge() {
        for (int step = 0; step < 3; step++) {
            world.blocks.put(new BlockPos(step, 0, step), Blocks.STONE.defaultBlockState());
            if (step > 0) {
                world.blocks.put(new BlockPos(step, 0, step - 1), Blocks.STONE.defaultBlockState());
            }
        }
        final ClutchPlanner aboveCorner = planner(new Vec3(2.549, 2.045, 2.549), 0, false, 0);
        assertNull(aboveCorner.find(new Vec3(0.175, -0.17, 0.175), false, 0.08, 0));

        final ClutchPlanner pastCorner = planner(new Vec3(3.161, 1, 3.161), 0, false, 0);
        final BlockHitResult hit = pastCorner.find(new Vec3(0.12, -0.0784, 0.12), true, 0.08, 0);
        assertNotNull(hit);
        assertEquals(new BlockPos(2, 0, 2), hit.getBlockPos());
    }

    @Test
    void protectsTheSlideAfterContactWithoutExtendingSafeGround() {
        world.blocks.put(BlockPos.ZERO, Blocks.STONE.defaultBlockState());
        final ClutchPlanner planner = planner(new Vec3(1.1, 1, 0.5), 0, false, 0);
        final Vec3 sliding = new Vec3(0.35, -0.0784, 0);
        assertNotNull(planner.find(sliding, true, 0.08, 0));
        world.blocks.put(BlockPos.ZERO.east(), Blocks.STONE.defaultBlockState());
        assertNull(planner.find(sliding, true, 0.08, 0));
    }

    private ClutchPlanner planner(Vec3 feet, int delay, boolean voidOnly, double minimumDrop) {
        final AABB box = new AABB(feet.x - 0.3, feet.y, feet.z - 0.3, feet.x + 0.3, feet.y + 1.8, feet.z + 0.3);
        final Vec3 eye = feet.add(0, 1.62, 0);
        return new ClutchPlanner(world, eye, box, 4.5, delay, voidOnly, minimumDrop,
                new Motion(Integer.MAX_VALUE, Vec3.ZERO, Vec3.ZERO, eye));
    }

    private static final class World implements CollisionGetter {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        private final WorldBorder border = new WorldBorder();

        @Override
        public WorldBorder getWorldBorder() {
            return border;
        }

        @Override
        public BlockGetter getChunkForCollisions(int x, int z) {
            return this;
        }

        @Override
        public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB bounds) {
            return List.of();
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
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
