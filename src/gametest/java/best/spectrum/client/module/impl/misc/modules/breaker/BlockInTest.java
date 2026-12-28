/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.rotation.RotationManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.ClientInput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

public final class BlockInTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final BlockPos feet = buildCorner(world);
            final BlockPos roof = feet.above(2);
            final List<BlockPos> shell = List.of(feet.north(), feet.west(), feet.north().above(), feet.west().above(),
                    roof);
            context.waitFor(client -> client.player.getInventory().getItem(2).is(Items.WOOL.white())
                    && client.level.getBlockState(feet.offset(2, 0, 2)).is(Blocks.BED.red())
                    && client.level.getBlockState(roof.south()).is(Blocks.OBSIDIAN));
            final ModuleManager modules = ModuleManager.getInstance();
            final Breaker breaker = modules.find(Breaker.class).orElseThrow();
            try {
                context.runOnClient(client -> {
                    final BooleanSetting blockIn = (BooleanSetting) setting(breaker, "block-in");
                    if (blockIn.get() || !setting(breaker, "corner-only").get().equals(true)
                            || !setting(breaker, "place-delay").get().equals(0)
                            || !setting(breaker, "raycast").get().equals(true)) {
                        throw new AssertionError("Unexpected Block-In defaults");
                    }
                    blockIn.set(true);
                    modules.setEnabled(breaker, true);
                });
                context.waitFor(client -> BreakManager.getInstance().progress() > 0, 10);
                context.runOnClient(client -> {
                    if (placed(client.level, shell) != 0) {
                        throw new AssertionError("Standing near the corner without touching it triggered Block-In");
                    }
                });
                context.getInput().lookAt(-45, 0);
                context.getInput().holdKey(options -> options.keyUp);
                try {
                    context.waitFor(client -> client.player.getBoundingBox().maxX > feet.getX() + 0.999
                            && client.player.getBoundingBox().maxZ > feet.getZ() + 0.999, 10);
                } finally {
                    context.getInput().releaseKey(options -> options.keyUp);
                }
                checkShell(context, world, breaker, shell, 0, true);
                context.runOnClient(client -> ((IntSetting) setting(breaker, "place-delay")).set(20));
                checkRepair(context, world, breaker, feet.north().above());
                checkRepair(context, world, breaker, roof);
                context.runOnClient(client -> ((IntSetting) setting(breaker, "place-delay")).set(0));
                context.runOnClient(client -> modules.setEnabled(breaker, false));
                checkDiagonalRoof(context, world, breaker, roof);

                world.getServer().runOnServer(server -> {
                    for (final BlockPos pos : shell) {
                        server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                    }
                    for (final BlockPos pos : List.of(roof.south(), roof.east(), roof.east().south())) {
                        server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                    }
                });
                context.waitFor(client -> placed(client.level, shell) == 0 && client.level.isEmptyBlock(roof.south())
                        && client.level.isEmptyBlock(roof.east()) && client.level.isEmptyBlock(roof.east().south()));
                checkShell(context, world, breaker, shell, 2, false);
                context.runOnClient(client -> modules.setEnabled(breaker, false));
                final List<BlockPos> helpers = List.of(roof.north(), roof.east(), roof.south(), roof.west());
                if (world.getServer().computeOnServer(server -> placed(server.overworld(), helpers)) != 0) {
                    throw new AssertionError("A flat defense must not trigger extra roof supports");
                }
                checkOptionalSettings(context, world, breaker, feet);
            } finally {
                context.runOnClient(client -> {
                    modules.setEnabled(breaker, false);
                    breaker.groups().forEach(group -> group.settings().forEach(Setting::reset));
                });
            }
        }
    }

    private static void checkRepair(ClientGameTestContext context, TestSingleplayerContext world,
                                    Breaker breaker, BlockPos wall) {
        // Start timing when the client can act on the opening, independent of server update latency.
        final class Opening {
            private boolean seen;

            @Subscribe
            private void onPlacement(PlacementRequestEvent event) {
                if (event.player().level().isEmptyBlock(wall)) {
                    seen = true;
                }
            }
        }
        final Opening opening = new Opening();
        final BreakManager breaks = BreakManager.getInstance();
        final BlockPos target = context.computeOnClient(client -> breaks.target(breaker));
        context.runOnClient(client -> EventManager.getInstance().register(opening));
        try {
            world.getServer().runOnServer(server ->
                    server.overworld().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState()));
            context.waitFor(client -> opening.seen, 12);
            context.runOnClient(client -> {
                if (!client.level.getBlockState(wall).is(Blocks.WOOL.white())
                        || !PlacementManager.getInstance().controls(breaker) || breaks.isBreaking()
                        || client.gameMode.isDestroying()) {
                    throw new AssertionError("Breaker must pause mining and repair on the first available input");
                }
            });
        } finally {
            context.runOnClient(client -> EventManager.getInstance().unregister(opening));
        }
        context.waitFor(client -> target.equals(breaks.target(breaker)), 1);
        context.waitFor(client -> target.equals(breaks.target(breaker)) && breaks.progress() > 0, 5);
        world.getServer().waitFor(server -> server.overworld().getBlockState(wall).is(Blocks.WOOL.white()), 12);
    }

    private static void checkDiagonalRoof(ClientGameTestContext context, TestSingleplayerContext world,
                                          Breaker breaker, BlockPos roof) {
        final BlockPos diagonal = roof.east().south();
        final List<BlockPos> helpers = List.of(roof.east(), roof.south());
        world.getServer().runOnServer(server -> {
            server.overworld().setBlockAndUpdate(roof, Blocks.AIR.defaultBlockState());
            server.overworld().setBlockAndUpdate(roof.south(), Blocks.AIR.defaultBlockState());
            server.overworld().setBlockAndUpdate(diagonal, Blocks.OBSIDIAN.defaultBlockState());
        });
        context.waitFor(client -> client.level.isEmptyBlock(roof) && client.level.isEmptyBlock(roof.south())
                && client.level.getBlockState(diagonal).is(Blocks.OBSIDIAN));
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, true));
        context.waitFor(client -> placed(client.level, helpers) == 1 && client.level.isEmptyBlock(roof), 10);
        context.waitFor(client -> client.level.getBlockState(roof).is(Blocks.WOOL.white()), 1);
        world.getServer().waitFor(server -> placed(server.overworld(), helpers) == 1
                && server.overworld().getBlockState(roof).is(Blocks.WOOL.white())
                && server.overworld().isEmptyBlock(roof.north()) && server.overworld().isEmptyBlock(roof.west()), 15);
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, false));
    }

    private static void checkOptionalSettings(ClientGameTestContext context, TestSingleplayerContext world,
                                              Breaker breaker, BlockPos feet) {
        // Leave the opening below an overhang. Its only support faces away from the player.
        final BlockPos gap = feet.north();
        world.getServer().runOnServer(server -> {
            // Close the free route over the walls so the mining check below requires a real opening.
            server.overworld().setBlockAndUpdate(feet.above(2), Blocks.BEDROCK.defaultBlockState());
            server.overworld().setBlockAndUpdate(feet.below(), Blocks.BEDROCK.defaultBlockState());
            for (final BlockPos pos : List.of(gap, gap.below(), feet.east(), feet.east().above())) {
                server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            }
        });
        context.waitFor(client -> client.level.isEmptyBlock(gap.below()) && client.level.isEmptyBlock(feet.east()));
        context.runOnClient(client -> {
            ((BooleanSetting) setting(breaker, "corner-only")).set(false);
            ((IntSetting) setting(breaker, "place-delay")).set(0);
            ModuleManager.getInstance().setEnabled(breaker, true);
        });
        context.waitFor(client -> client.level.getBlockState(feet.east().above()).is(Blocks.WOOL.white()), 10);
        context.waitFor(client -> BreakManager.getInstance().target(breaker) != null, 10);
        context.runOnClient(client -> {
            if (!client.level.isEmptyBlock(gap)) {
                throw new AssertionError("Raycast placed against a hidden face");
            }
            ModuleManager.getInstance().setEnabled(breaker, false);
            ((BooleanSetting) setting(breaker, "raycast")).set(false);
            ((BooleanSetting) setting(breaker, "movement-fix")).set(false);
        });
        world.getServer().runOnServer(server -> {
            server.overworld().setBlockAndUpdate(feet.east(), Blocks.AIR.defaultBlockState());
            server.overworld().setBlockAndUpdate(feet.east().above(), Blocks.AIR.defaultBlockState());
        });
        context.waitFor(client -> client.level.isEmptyBlock(feet.east()) && client.level.isEmptyBlock(feet.east().above()));
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, true));
        context.waitFor(client -> client.level.getBlockState(gap).is(Blocks.WOOL.white()), 10);
        context.runOnClient(client -> checkTurn(breaker, client.player.input, false));
        context.waitFor(client -> client.level.getBlockState(feet.east().above()).is(Blocks.WOOL.white()), 10);
        world.getServer().waitFor(server -> server.overworld().getBlockState(gap).is(Blocks.WOOL.white()), 15);

        // The cheapest route now goes through a wall that Block-In just placed.
        final BlockPos bed = feet.offset(2, 0, 2);
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed)
                && server.overworld().isEmptyBlock(bed.south())
                && (server.overworld().isEmptyBlock(feet.east()) || server.overworld().isEmptyBlock(feet.east().above()))
                && world.getConnection().getServerPlayer().getMainHandItem().is(Items.NETHERITE_SWORD), 60);
    }

    private static void checkTurn(Breaker breaker, ClientInput input, boolean fix) {
        final Input forward = new Input(true, false, false, false, false, false, false);
        final boolean corrected = !RotationManager.getInstance().movementInput(input, forward).equals(forward);
        if (!PlacementManager.getInstance().controls(breaker) || corrected != fix) {
            throw new AssertionError("Unexpected placement turn with Movement Fix " + fix);
        }
    }

    private static BlockPos buildCorner(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            final ServerPlayer player = world.getConnection().getServerPlayer();
            player.getInventory().setItem(0, new ItemStack(Items.NETHERITE_SWORD));
            player.getInventory().setItem(1, new ItemStack(Items.TNT));
            player.getInventory().setItem(2, new ItemStack(Items.WOOL.white(), 32));
            final BlockPos feet = player.blockPosition();
            final ServerLevel level = server.overworld();
            for (int y = 0; y < 2; y++) {
                level.setBlockAndUpdate(feet.above(y).east(), Blocks.OBSIDIAN.defaultBlockState());
                level.setBlockAndUpdate(feet.above(y).south(), Blocks.OBSIDIAN.defaultBlockState());
            }
            level.setBlockAndUpdate(feet.south().above(2), Blocks.OBSIDIAN.defaultBlockState());
            final BlockPos bed = feet.offset(2, 0, 2);
            final BlockState state = Blocks.BED.red().defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            level.setBlock(bed, state.setValue(BlockStateProperties.BED_PART, BedPart.FOOT),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.setBlockAndUpdate(bed.south(), state.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
            return feet;
        });
    }

    private static void checkShell(ClientGameTestContext context, TestSingleplayerContext world, Breaker breaker,
                                   List<BlockPos> shell, int delay, boolean roof) {
        context.runOnClient(client -> {
            ((IntSetting) setting(breaker, "place-delay")).set(delay);
            ModuleManager.getInstance().setEnabled(breaker, true);
        });
        final int expected = roof ? shell.size() : shell.size() - 1;
        for (int i = 1; i <= expected; i++) {
            final int count = i;
            final int ticks = context.waitFor(client -> placed(client.level, shell) == count, 12);
            if (i == 1) {
                context.runOnClient(client -> checkTurn(breaker, client.player.input, true));
            }
            if (i > 1 && ticks != delay + 1) {
                throw new AssertionError("Placement " + i + " took " + ticks + " ticks with delay " + delay);
            }
        }
        final BreakManager breaks = BreakManager.getInstance();
        context.waitFor(client -> breaks.target(breaker) != null && breaks.progress() > 0, 12);
        world.getServer().waitFor(server -> placed(server.overworld(), shell) == expected
                && server.overworld().isEmptyBlock(shell.getLast()) != roof, 15);
    }

    private static long placed(BlockGetter level, List<BlockPos> shell) {
        return shell.stream().filter(pos -> level.getBlockState(pos).is(Blocks.WOOL.white())).count();
    }

    private static Setting<?> setting(Breaker breaker, String id) {
        return breaker.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }
}
