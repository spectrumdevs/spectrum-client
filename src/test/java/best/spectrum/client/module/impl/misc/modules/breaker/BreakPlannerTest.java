/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.util.chat.TeamName;
import best.spectrum.client.util.placement.BlockSupport;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BreakPlannerTest {
    private static final BlockPos BED = BlockPos.ZERO;
    private static final Vec3 EYE = new Vec3(0.5, 1.6, -2.5);
    private final World world = new World();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void picksTheFasterRouteAndPrefersTheClosestFirstBreakOnATie() {
        final BlockPos front = BED.north();
        final BlockPos top = BED.above();
        final BlockPos outer = top.north();
        world.blocks.put(BED, Blocks.BED.red().defaultBlockState());
        world.blocks.put(front, Blocks.OBSIDIAN.defaultBlockState());
        world.blocks.put(top, Blocks.WOOL.white().defaultBlockState());
        world.blocks.put(outer, Blocks.WOOL.white().defaultBlockState());
        surround(BED, top);
        final Map<BlockPos, Double> ticks = new HashMap<>(Map.of(BED, 1D, front, 9D, top, 3D, outer, 3D));
        final BreakPlanner planner = new BreakPlanner(world, EYE, 4.5,
                pos -> ticks.getOrDefault(pos, Double.POSITIVE_INFINITY));

        assertEquals(List.of(outer, top, BED), planner.plan(false, BedTeam.NONE));
        ticks.put(front, 6D);
        assertEquals(List.of(outer, top, BED), planner.plan(false, BedTeam.NONE));
        assertEquals(List.of(front, BED), new BreakPlanner(world, EYE.subtract(0, 1, 0), 4.5, planner.cost())
                .plan(false, BedTeam.NONE));
        ticks.put(front, 5D);
        assertEquals(List.of(front, BED), planner.plan(false, BedTeam.NONE));
        world.blocks.remove(outer);
        assertEquals(List.of(top, BED), planner.plan(false, BedTeam.NONE));
    }

    @Test
    void raycastOnlyChargesTheBlocksNeededToExposeTheBed() {
        final BlockPos front = BED.north();
        final BlockPos upper = front.above();
        final BlockPos top = BED.above();
        world.blocks.put(BED, Blocks.BED.red().defaultBlockState());
        world.blocks.put(front, Blocks.OBSIDIAN.defaultBlockState());
        world.blocks.put(upper, Blocks.WOOL.white().defaultBlockState());
        world.blocks.put(top, Blocks.WOOL.white().defaultBlockState());
        final Map<BlockPos, Double> ticks = new HashMap<>(Map.of(BED, 1D, front, 9D, upper, 3D, top, 3D));
        final BreakPlanner planner = new BreakPlanner(world, new Vec3(0.5, 2.15, -2.5), 4.5, ticks::get);

        assertEquals(List.of(BED), planner.plan(false, BedTeam.NONE));
        assertTrue(planner.plan(true, BedTeam.NONE, true).isEmpty());
        assertEquals(List.of(upper, top, BED), planner.plan(false, BedTeam.NONE, true));
        ticks.put(front, 6D);
        assertEquals(List.of(upper, top, BED), planner.plan(false, BedTeam.NONE, true));
        ticks.put(front, 5D);
        assertEquals(List.of(front, BED), planner.plan(false, BedTeam.NONE, true));
    }

    @Test
    void raycastUsesTheVisibleStripOfABedAboveASlabAndRejectsSolidCover() {
        world.blocks.put(BED, Blocks.BED.red().defaultBlockState());
        world.blocks.put(BED.north(), Blocks.STONE_SLAB.defaultBlockState());
        final BreakPlanner planner = new BreakPlanner(world, new Vec3(0.5, 0.54, -2.5), 4.5, world::ticks);
        for (final boolean nuke : new boolean[]{true, false}) {
            assertEquals(List.of(BED), planner.plan(nuke, BedTeam.NONE, true));
        }
        world.blocks.put(BED.north(), Blocks.BEDROCK.defaultBlockState());
        assertTrue(planner.plan(false, BedTeam.NONE, true).isEmpty());
        assertTrue(planner.plan(true, BedTeam.NONE, true).isEmpty());
        world.blocks.put(BED.east(2), Blocks.BED.red().defaultBlockState());
        assertEquals(List.of(BED.east(2)), planner.plan(true, BedTeam.NONE, true));
    }

    @Test
    void cheaperRearEntranceWinsOnlyWhenTheWholeDetourIsWithinReachAndBorder() {
        final BlockPos inner = BED.north();
        final BlockPos outer = inner.north();
        final BlockPos rear = BED.south();
        world.blocks.put(BED, Blocks.BED.red().defaultBlockState());
        for (final BlockPos pos : List.of(inner, outer, rear)) {
            world.blocks.put(pos, Blocks.WOOL.white().defaultBlockState());
        }
        surround(BED, inner);
        final BreakPlanner planner = new BreakPlanner(world, EYE, 3.56, world::ticks);
        assertEquals(List.of(rear, BED), planner.plan(false, BedTeam.NONE));
        assertEquals(List.of(outer, inner, BED), new BreakPlanner(world, EYE, 3.54, world::ticks)
                .plan(false, BedTeam.NONE));
        world.border.setCenter(0, -2.5);
        world.border.setSize(7);
        assertEquals(List.of(outer, inner, BED), planner.plan(false, BedTeam.NONE));
    }

    @Test
    void sealedAirPocketsAreNotOpenings() {
        world.blocks.put(BED, Blocks.BED.blue().defaultBlockState());
        surround(BED, BED.north());
        world.blocks.remove(BED.north());
        final BreakPlanner planner = new BreakPlanner(world, EYE, 4.5,
                pos -> pos.equals(BED) ? 1 : Double.POSITIVE_INFINITY);

        assertTrue(planner.plan(false, BedTeam.NONE).isEmpty());
        assertEquals(List.of(BED), planner.plan(true, BedTeam.NONE));
        world.blocks.put(BED.north().above(), Blocks.WATER.defaultBlockState());
        assertEquals(List.of(BED), planner.plan(false, BedTeam.NONE));
    }

    @Test
    void considersBothBedHalvesAndTargetsTheNearestDirectlyInNuke() {
        final BlockState foot = Blocks.BED.green().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(BlockStateProperties.BED_PART, BedPart.FOOT);
        world.blocks.put(BED, foot);
        world.blocks.put(BED.east(), foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        world.blocks.put(BED.north(), Blocks.STONE.defaultBlockState());
        surround(BED);
        final BreakPlanner planner = new BreakPlanner(world, EYE.subtract(0, 1, 0), 4.5, world::ticks);

        assertEquals(List.of(BED.east()), planner.plan(false, BedTeam.NONE));
        assertEquals(List.of(BED), planner.plan(true, BedTeam.NONE));
    }

    @Test
    void recognizesAllBedWarsLettersAndKeepsRanksOutOfTeamDetection() {
        final TeamName plain = TeamName.parse(Component.literal("Alex"), "Alex");
        final List<DyeColor> colors = List.of(DyeColor.RED, DyeColor.BLUE, DyeColor.LIME, DyeColor.YELLOW,
                DyeColor.CYAN, DyeColor.WHITE, DyeColor.PINK, DyeColor.LIGHT_GRAY);
        for (int i = 0; i < colors.size(); i++) {
            final String tag = "RBGYAWPS".substring(i, i + 1);
            final TeamName name = TeamName.parse(Component.literal("§6[MVP+] §f" + tag + " Alex"), "Alex");
            assertEquals(colors.get(i), BedTeam.identify(null, name, plain));
            assertEquals(colors.get(i), BedTeam.identify(null, plain, name));
            assertTrue(name.matches(TeamName.parse(Component.literal(tag + " Steve"), "Steve")));
        }
        final TeamName rank = TeamName.parse(Component.empty().append(Component.literal("[VIP] ")
                .withStyle(ChatFormatting.GREEN)).append("Alex"), "Alex");
        assertNull(BedTeam.identify(null, rank, plain));
        assertFalse(TeamName.parse(Component.literal("R Alex"), "Alex")
                .matches(TeamName.parse(Component.literal("B Steve"), "Steve")));
    }

    @Test
    void supportsScoreboardNamesColorsAndDyedArmor() {
        final TeamName plain = new TeamName(null, null);
        final PlayerTeam team = new Scoreboard().addPlayerTeam("orange");
        assertEquals(DyeColor.ORANGE, BedTeam.identify(team, plain, plain));
        team.setColor(Optional.of(TeamColor.AQUA));
        assertEquals(DyeColor.CYAN, BedTeam.identify(team, plain, plain));
        final TeamName styled = TeamName.parse(Component.literal("Alex").withStyle(ChatFormatting.LIGHT_PURPLE), "Alex");
        assertEquals(DyeColor.PINK, BedTeam.identify(null, styled, plain));
        for (final DyeColor dye : DyeColor.VALUES) {
            final int rgb = DyedItemColor.applyDyes((DyedItemColor) null, List.of(dye)).rgb();
            assertEquals(dye, BedTeam.armorColor(rgb & 0xffffff));
        }
        assertNull(BedTeam.armorColor(0x123456));
    }

    @Test
    void skipsFriendlyHalvesEvenAsStepsTowardAnotherBed() {
        final BlockState foot = Blocks.BED.lightBlue().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
                .setValue(BlockStateProperties.BED_PART, BedPart.FOOT);
        world.blocks.put(BED.north(2), foot);
        world.blocks.put(BED.north(), foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        world.blocks.put(BED, Blocks.BED.red().defaultBlockState());
        surround(BED);
        final BreakPlanner planner = new BreakPlanner(world, EYE.subtract(0, 1, 0), 4.5, world::ticks);
        final BedTeam aqua = new BedTeam(DyeColor.CYAN, false);
        assertTrue(planner.plan(false, aqua).isEmpty());
        assertEquals(List.of(BED), planner.plan(true, aqua));
        assertEquals(List.of(BED.north(2)), planner.plan(true, BedTeam.NONE));
        world.blocks.put(BED.east(), Blocks.BED.yellow().defaultBlockState());
        assertEquals(List.of(BED.east()), planner.plan(false, aqua));
    }

    @Test
    void checksTheSameLegacyDefenseForBothHalvesAndTrustsModernBedDye() {
        final BlockState foot = Blocks.BED.red().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
                .setValue(BlockStateProperties.BED_PART, BedPart.FOOT);
        final BlockState head = foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD);
        world.blocks.put(BED, foot);
        world.blocks.put(BED.east(), head);
        final BedTeam green = new BedTeam(DyeColor.GREEN, true);
        assertFalse(new BedTeam(DyeColor.RED, true).owns(world, BED, foot));
        world.blocks.put(BED.east(2), Blocks.WOOL.lime().defaultBlockState());
        assertTrue(green.owns(world, BED, foot));
        assertTrue(green.owns(world, BED.east(), head));
        assertFalse(new BedTeam(DyeColor.GREEN, false).owns(world, BED, foot));
        world.blocks.put(BED.west(), Blocks.WOOL.blue().defaultBlockState());
        assertFalse(green.owns(world, BED, foot));
    }

    @Test
    void bothModesRespectVanillaReachAndTheWorldBorder() {
        final Vec3 eye = new Vec3(0.5, 0.5, 0.5);
        final BlockPos pos = BED.south(3);
        world.blocks.put(pos, Blocks.BED.red().defaultBlockState());
        for (final boolean nuke : new boolean[]{false, true}) {
            assertTrue(new BreakPlanner(world, eye, 2.5, p -> 1).plan(nuke, BedTeam.NONE).isEmpty());
            assertEquals(List.of(pos), new BreakPlanner(world, eye, 2.51, p -> 1).plan(nuke, BedTeam.NONE));
        }
        world.border.setSize(4);
        final BreakPlanner planner = new BreakPlanner(world, eye, 4.5, p -> 1);
        assertTrue(planner.plan(false, BedTeam.NONE).isEmpty());
        assertTrue(planner.plan(true, BedTeam.NONE).isEmpty());
    }

    @Test
    void blockInRequiresContactWithTwoPerpendicularWallsTowardTheBed() {
        final BlockPos feet = BED.north(2).west(2);
        final AABB touching = new AABB(0.4, 0, 0.4, 1, 1.8, 1).move(feet);
        world.blocks.put(feet.east(), Blocks.OBSIDIAN.defaultBlockState());
        assertFalse(BlockInPlanner.inCorner(world, feet, touching, BED));
        world.blocks.put(feet.south().above(), Blocks.WOOL.white().defaultBlockState());
        assertTrue(BlockInPlanner.inCorner(world, feet, touching, BED));
        assertFalse(BlockInPlanner.inCorner(world, feet, touching.move(-0.2, 0, 0), BED));
        assertFalse(BlockInPlanner.inCorner(world, feet, touching, feet.north().east()));
    }

    @Test
    void blockInNeedsSupportEvenWhenRaycastingIsOff() {
        final BlockPos target = BED.north();
        assertNull(BlockSupport.find(world, target, EYE, 4.5, false, null).hit());
        world.blocks.put(target.above(), Blocks.OBSIDIAN.defaultBlockState());
        // The underside of this overhang faces away from the player's eyes.
        assertNull(BlockSupport.find(world, target, EYE, 4.5, true, null).hit());
        assertEquals(Direction.DOWN, BlockSupport.find(world, target, EYE, 4.5, false, null).hit().getDirection());
        assertNull(BlockSupport.find(world, target, EYE, 1, false, null).hit());
        world.blocks.put(target.below(), Blocks.STONE_SLAB.defaultBlockState());
        assertEquals(Direction.UP, BlockSupport.find(world, target, EYE, 4.5, true, null).hit().getDirection());
    }

    private void surround(BlockPos... positions) {
        for (final BlockPos pos : positions) {
            for (final Direction side : Direction.values()) {
                world.blocks.putIfAbsent(pos.relative(side), Blocks.BEDROCK.defaultBlockState());
            }
        }
    }

    private static final class World implements CollisionGetter {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        private final WorldBorder border = new WorldBorder();

        private double ticks(BlockPos pos) {
            return getBlockState(pos).is(Blocks.BEDROCK) ? Double.POSITIVE_INFINITY : 1;
        }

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
