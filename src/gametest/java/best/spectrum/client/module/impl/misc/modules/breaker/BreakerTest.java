/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.event.BlockInteractionEvent;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.aura.Aura;
import best.spectrum.client.module.impl.player.modules.AutoTool;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.rotation.RotationManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;

import java.util.Optional;
import java.util.Set;

public final class BreakerTest implements FabricClientGameTest {
    private final BreakManager breaks = BreakManager.getInstance();
    private final RotationManager rotations = RotationManager.getInstance();
    private boolean inputOpen;
    private boolean hitBedSurface;
    private boolean checkingDoubleRaycast;
    private boolean missedDoubleRaycast;
    private int miningCalls;
    private int outsideInput;

    @Subscribe
    private void onInput(PostHotbarInputEvent event) {
        inputOpen = true;
    }

    @Subscribe
    private void onMovement(SendMovementPacketsEvent.Pre event) {
        inputOpen = false;
    }

    @Subscribe
    private void onInteraction(BlockInteractionEvent event) {
        if (!breaks.isMining() || event.action() == BlockInteractionEvent.Action.USE) return;
        miningCalls++;
        if (!inputOpen || event.action() != BlockInteractionEvent.Action.CONTINUE_DESTROY) {
            outsideInput++;
        }
        inputOpen = false;
        if (event.minecraft().hitResult instanceof BlockHitResult hit) {
            final Vec3 eye = event.minecraft().player.getEyePosition();
            final BlockHitResult first = event.minecraft().level.clip(new ClipContext(eye,
                    eye.lerp(hit.getLocation(), 1.01), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                    event.minecraft().player));
            final boolean visible = first.getBlockPos().equals(hit.getBlockPos()) && first.getDirection() == hit.getDirection()
                    && first.getLocation().distanceToSqr(hit.getLocation()) < 1E-8;
            if (checkingDoubleRaycast && !visible) missedDoubleRaycast = true;
            if (event.minecraft().level.getBlockState(hit.getBlockPos()).is(Blocks.BED.red())) {
                hitBedSurface = visible;
            }
        }
    }

    private record CloseTunnel(Breaker breaker, BlockPos front) {
        @Subscribe(phase = EventPhase.LATE)
        private void onInput(PostHotbarInputEvent event) {
            if (!front.south().equals(BreakManager.getInstance().target(breaker))) return;
            // Simulate the entrance closing after rotation but before Minecraft picks the block.
            event.minecraft().level.setBlock(front, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private record Rival(Module owner, BlockPos pos) {
        @Subscribe(phase = EventPhase.LATE)
        private void onRotation(RotationRequestEvent event) {
            BreakManager.getInstance().request(event, owner, pos, 2, false);
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final BlockPos bed = world.getServer().computeOnServer(server ->
                    world.getConnection().getServerPlayer().blockPosition().south(4));
            final ModuleManager modules = ModuleManager.getInstance();
            final Breaker breaker = modules.find(Breaker.class).orElseThrow();
            final AutoTool autoTool = modules.find(AutoTool.class).orElseThrow();
            context.getInput().lookAt(-8, 28);
            try {
                context.runOnClient(client -> {
                    if (!setting(breaker, "break-raycast").get().equals(false)) {
                        throw new AssertionError("Mining Raycast should be off by default");
                    }
                    if (!setting(breaker, "double-mine").get().equals(false)) {
                        throw new AssertionError("Double Mine should be off by default");
                    }
                    if (setting(breaker, "same-tool-only").isVisible()
                            || !setting(breaker, "same-tool-only").get().equals(true)) {
                        throw new AssertionError("Same Tool Only should be hidden and on by default");
                    }
                    EventManager.getInstance().register(this);
                });
                world.getServer().runOnServer(server ->
                        server.overworld().getGameRules().set(GameRules.BLOCK_DROPS, false, server));
                checkBareHandDoubleMine(context, world, breaker, bed.above());
                checkPickup(context, world, breaker, bed.above());
                world.getServer().runOnServer(server -> {
                    server.overworld().getGameRules().set(GameRules.BLOCK_DROPS, true, server);
                    final Inventory inventory = world.getConnection().getServerPlayer().getInventory();
                    inventory.setItem(0, new ItemStack(Items.NETHERITE_SWORD));
                    inventory.setItem(1, new ItemStack(Items.DIAMOND_AXE));
                    inventory.setItem(2, new ItemStack(Items.SHEARS));
                    inventory.setItem(3, new ItemStack(Items.DIAMOND_PICKAXE));
                    inventory.setItem(4, new ItemStack(Items.SHIELD));
                    inventory.setItem(5, new ItemStack(Items.IRON_SPEAR));
                });
                context.waitFor(client -> client.player.getInventory().getItem(2).is(Items.SHEARS));
                checkDetour(context, world, breaker, bed);
                checkRaycast(context, world, breaker, bed.above());
                checkDoubleMine(context, world, breaker, bed.above());
                defend(context, world, bed, Blocks.WOOL.white(), Blocks.OAK_PLANKS, Blocks.OBSIDIAN);
                context.runOnClient(client -> {
                    if (breaker.category() != ModuleCategory.MISC || setting(breaker, "mode").get() != Breaker.Mode.LEGIT
                            || !setting(breaker, "targets").get().equals(Set.of(Breaker.Target.BEDS))
                            || !setting(breaker, "teams").get().equals(true)
                            || !setting(breaker, "prefer-aura").get().equals(false)
                            || !setting(breaker, "breaking-indicator").get().equals(true)
                            || !setting(breaker, "show-path").get().equals(false)) {
                        throw new AssertionError("Unexpected Breaker defaults");
                    }
                    set(breaker, "show-path", true);
                    modules.setEnabled(breaker, true);
                });
                checkLegit(context, world, breaker, bed);
                context.runOnClient(client -> {
                    modules.setEnabled(autoTool, true);
                    set(breaker, "targets", Set.of());
                });
                defend(context, world, bed, Blocks.OBSIDIAN, Blocks.OAK_PLANKS, Blocks.BEDROCK);
                context.waitTicks(4);
                context.runOnClient(client -> {
                    if (breaks.target(breaker) != null || client.gameMode.isDestroying()) {
                        throw new AssertionError("Empty targets must stop mining");
                    }
                });
                checkInterruptions(context, world, breaker, autoTool, bed.north(2));
                checkTeamsAndAura(context, world, breaker, bed);
                context.getInput().pressKey(options -> options.keyHotbarSlots[5]);
                context.waitFor(client -> client.player.getMainHandItem().is(Items.IRON_SPEAR));
                context.runOnClient(client -> {
                    set(breaker, "mode", Breaker.Mode.NUKE);
                    if (setting(breaker, "show-path").isVisible() || setting(breaker, "double-mine").isVisible()) {
                        throw new AssertionError("Nuke has no planned defense path");
                    }
                    modules.setEnabled(breaker, true);
                });
                context.waitFor(client -> bed.equals(breaks.target(breaker)), 10);
                world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed)
                        && server.overworld().isEmptyBlock(bed.south())
                        && world.getConnection().getServerPlayer().getMainHandItem().is(Items.IRON_SPEAR), 25);
                context.runOnClient(client -> {
                    if (!client.level.getBlockState(bed.north(2)).is(Blocks.OBSIDIAN)
                            || !client.level.getBlockState(bed.north()).is(Blocks.OAK_PLANKS)) {
                        throw new AssertionError("Nuke must leave the defense intact");
                    }
                    if (miningCalls == 0 || outsideInput != 0) {
                        throw new AssertionError(outsideInput + " of " + miningCalls
                                + " managed mining calls occurred outside vanilla input or twice in one tick");
                    }
                });
            } finally {
                context.runOnClient(client -> {
                    EventManager.getInstance().unregister(this);
                    modules.setEnabled(breaker, false);
                    modules.setEnabled(autoTool, false);
                    breaker.groups().forEach(group -> group.settings().forEach(Setting::reset));
                });
            }
        }
    }

    private void checkBareHandDoubleMine(ClientGameTestContext context, TestSingleplayerContext world,
                                         Breaker breaker, BlockPos bed) {
        final BlockPos front = bed.north(2);
        final BlockPos inner = bed.north();
        context.runOnClient(client -> {
            if (!client.player.getInventory().isEmpty()) throw new AssertionError("Expected an empty inventory");
            set(breaker, "break-raycast", true);
            set(breaker, "double-mine", true);
            checkingDoubleRaycast = true;
        });
        for (final Block block : new Block[]{Blocks.WOOL.white(), Blocks.COBBLESTONE}) {
            final Block next = block == Blocks.COBBLESTONE ? block : Blocks.WOOL.yellow();
            defend(context, world, bed, block, next, Blocks.BEDROCK);
            context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, true));
            context.waitFor(client -> front.equals(breaks.target(breaker)) && inner.equals(breaks.secondaryTarget(breaker))
                    && breaks.secondaryProgress() >= 0.5F && !client.level.isEmptyBlock(front), 125);
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                    && !server.overworld().isEmptyBlock(inner)
                    && world.getConnection().getServerPlayer().getMainHandItem().isEmpty(), 125);
            // A fresh break by hand takes 24 ticks for wool and 200 for cobblestone.
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(inner), 8);
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed), 25);
            context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, false));
        }

        checkSingleLayer(context, world, breaker, bed, 0);
        defend(context, world, bed, Blocks.WOOL.white(), Blocks.COBBLESTONE, Blocks.BEDROCK);
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, true));
        context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() > 0, 15);
        context.runOnClient(client -> {
            if (breaks.secondaryTarget(breaker) != null) {
                throw new AssertionError("An empty hand must not pair wool and cobblestone with Same Tool Only");
            }
            ModuleManager.getInstance().setEnabled(breaker, false);
            checkingDoubleRaycast = false;
            setting(breaker, "double-mine").reset();
            setting(breaker, "break-raycast").reset();
        });
    }

    private void checkSingleLayer(ClientGameTestContext context, TestSingleplayerContext world,
                                  Breaker breaker, BlockPos bed, int slot) {
        final BlockPos cover = bed.north();
        defend(context, world, bed, Blocks.AIR, Blocks.WOOL.white(), Blocks.BEDROCK);
        context.runOnClient(client -> {
            hitBedSurface = false;
            ModuleManager.getInstance().setEnabled(breaker, true);
        });
        context.waitFor(client -> cover.equals(breaks.target(breaker)) && breaks.progress() > 0, 15);
        context.runOnClient(client -> {
            if (!bed.equals(breaks.secondaryTarget(breaker)) || breaks.secondaryProgress() <= 0) {
                throw new AssertionError("The bed should start while its only layer is still intact");
            }
        });
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(cover)
                && server.overworld().getBlockState(bed).is(Blocks.BED.red())
                && world.getConnection().getServerPlayer().getInventory().getSelectedSlot() == slot, 30);
        // A fresh bed break takes six ticks, even before the normal mining cooldown.
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed)
                && server.overworld().isEmptyBlock(bed.south())
                && world.getConnection().getServerPlayer().getInventory().getSelectedSlot() == slot, 4);
        context.runOnClient(client -> {
            ModuleManager.getInstance().setEnabled(breaker, false);
            if (!hitBedSurface) throw new AssertionError("The bed must be visible when it breaks");
        });
    }

    private void checkPickup(ClientGameTestContext context, TestSingleplayerContext world, Breaker breaker,
                             BlockPos bed) {
        final Block wool = Blocks.WOOL.yellow();
        final BlockPos inner = bed.north();
        final BlockPos outer = inner.north();
        defend(context, world, bed, wool, wool, Blocks.BEDROCK);
        context.runOnClient(client -> {
            if (!client.player.getMainHandItem().isEmpty()) throw new AssertionError("Expected an empty hand");
            set(breaker, "break-raycast", true);
            set(breaker, "show-path", true);
            set(breaker, "block-in", true);
            ModuleManager.getInstance().setEnabled(breaker, true);
        });
        context.waitFor(client -> client.level.isEmptyBlock(outer), 45);
        context.waitFor(client -> inner.equals(breaks.target(breaker)) && breaks.progress() >= 0.25F, 16);
        // Reproduce the outer block filling the empty hand during the next break.
        world.getServer().runOnServer(server -> world.getConnection().getServerPlayer().getInventory()
                .setItem(0, new ItemStack(wool)));
        context.waitFor(client -> client.player.getMainHandItem().is(wool.asItem()), 8);
        context.waitTicks(2);
        context.runOnClient(client -> {
            if (!inner.equals(breaks.target(breaker)) || breaks.progress() <= 0.25F) {
                throw new AssertionError("Picking up wool restarted mining");
            }
        });
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(inner)
                && server.overworld().isEmptyBlock(bed), 55);
        context.runOnClient(client -> {
            ModuleManager.getInstance().setEnabled(breaker, false);
            setting(breaker, "break-raycast").reset();
            setting(breaker, "block-in").reset();
            setting(breaker, "show-path").reset();
        });
    }

    private void checkDetour(ClientGameTestContext context, TestSingleplayerContext world,
                             Breaker breaker, BlockPos bed) {
        final BlockPos side = bed.east();
        final Block wool = Blocks.WOOL.white();
        final ModuleManager modules = ModuleManager.getInstance();
        defend(context, world, bed, wool, wool, Blocks.OBSIDIAN);
        world.getServer().runOnServer(server -> server.overworld().setBlockAndUpdate(side, wool.defaultBlockState()));
        context.waitFor(client -> client.level.getBlockState(side).is(wool));
        context.runOnClient(client -> modules.setEnabled(breaker, true));
        context.waitFor(client -> breaks.target(breaker) != null, 10);
        context.runOnClient(client -> {
            if (!side.equals(breaks.target(breaker))) {
                throw new AssertionError("The farther single wool should beat the two front wool blocks");
            }
        });
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(side)
                && server.overworld().isEmptyBlock(bed) && server.overworld().isEmptyBlock(bed.south())
                && server.overworld().getBlockState(bed.north()).is(wool)
                && server.overworld().getBlockState(bed.north(2)).is(wool), 40);
        context.runOnClient(client -> modules.setEnabled(breaker, false));

        // With shears and a diamond pickaxe the same two wool now beat a single obsidian.
        defend(context, world, bed, wool, wool, Blocks.OBSIDIAN);
        context.runOnClient(client -> modules.setEnabled(breaker, true));
        context.waitFor(client -> bed.north(2).equals(breaks.target(breaker)), 10);
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed.north(2))
                && server.overworld().isEmptyBlock(bed.north()) && server.overworld().isEmptyBlock(bed)
                && server.overworld().getBlockState(side).is(Blocks.OBSIDIAN), 50);
        context.runOnClient(client -> modules.setEnabled(breaker, false));
    }

    private void checkRaycast(ClientGameTestContext context, TestSingleplayerContext world,
                              Breaker breaker, BlockPos bed) {
        final ModuleManager modules = ModuleManager.getInstance();
        final BlockPos front = bed.north(2);
        final Block wool = Blocks.WOOL.white();
        context.runOnClient(client -> set(breaker, "break-raycast", true));
        // Raise the defense to eye level so the bed is visible through the cleared front tunnel.
        for (final Breaker.Mode mode : Breaker.Mode.values()) {
            defend(context, world, bed, wool, wool, Blocks.OBSIDIAN);
            world.getServer().runOnServer(server ->
                    server.overworld().setBlockAndUpdate(bed.east(), wool.defaultBlockState()));
            context.waitFor(client -> client.level.getBlockState(bed.east()).is(wool));
            context.runOnClient(client -> {
                hitBedSurface = false;
                set(breaker, "mode", mode);
                modules.setEnabled(breaker, true);
            });
            if (mode == Breaker.Mode.LEGIT) {
                context.waitFor(client -> breaks.target(breaker) != null, 10);
                context.runOnClient(client -> {
                    if (!front.equals(breaks.target(breaker))) {
                        throw new AssertionError("Raycast must skip the hidden single wool");
                    }
                });
            } else {
                context.waitTicks(8);
                context.runOnClient(client -> {
                    if (breaks.isBreaking() || client.gameMode.isDestroying() || client.level.isEmptyBlock(bed)
                            || !client.level.getBlockState(front).is(wool)
                            || !client.level.getBlockState(bed.north()).is(wool)) {
                        throw new AssertionError("Nuke must wait for a visible bed");
                    }
                });
                world.getServer().runOnServer(server -> {
                    server.overworld().setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
                    server.overworld().setBlockAndUpdate(bed.north(), Blocks.AIR.defaultBlockState());
                });
            }
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                    && server.overworld().isEmptyBlock(bed.north()) && server.overworld().isEmptyBlock(bed)
                    && server.overworld().isEmptyBlock(bed.south())
                    && server.overworld().getBlockState(bed.east()).is(wool), 50);
            context.runOnClient(client -> {
                modules.setEnabled(breaker, false);
                if (!hitBedSurface) {
                    throw new AssertionError(mode + " did not mine the visible bed surface");
                }
            });
        }
        final CloseTunnel cover = new CloseTunnel(breaker, front);
        defend(context, world, bed, wool, wool, Blocks.BEDROCK);
        context.runOnClient(client -> {
            setting(breaker, "mode").reset();
            EventManager.getInstance().register(cover);
            modules.setEnabled(breaker, true);
        });
        try {
            context.waitFor(client -> client.level.getBlockState(front).is(Blocks.BEDROCK), 25);
            context.runOnClient(client -> {
                if (breaks.isBreaking() || client.gameMode.isDestroying()) {
                    throw new AssertionError("A late obstruction must cancel mining");
                }
            });
            world.getServer().runOnServer(server -> {
                if (!server.overworld().getBlockState(bed.north()).is(wool)) {
                    throw new AssertionError("The covered inner block broke");
                }
            });
        } finally {
            context.runOnClient(client -> {
                EventManager.getInstance().unregister(cover);
                modules.setEnabled(breaker, false);
                client.level.setBlock(front, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE);
                setting(breaker, "break-raycast").reset();
            });
        }
        world.getServer().runOnServer(server -> {
            for (final BlockPos pos : BlockPos.betweenClosed(bed.offset(-1, -1, -2), bed.offset(1, 1, 2))) {
                server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            }
        });
    }

    private void checkDoubleMine(ClientGameTestContext context, TestSingleplayerContext world,
                                 Breaker breaker, BlockPos bed) {
        final ModuleManager modules = ModuleManager.getInstance();
        final BlockPos outer = bed.north(3);
        final BlockPos front = bed.north(2);
        final BlockPos inner = bed.north();
        try {
            for (final boolean raycast : new boolean[] {false, true}) {
                defend(context, world, bed, Blocks.OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.BEDROCK);
                world.getServer().runOnServer(server -> {
                    final ServerLevel level = server.overworld();
                    level.setBlockAndUpdate(outer, Blocks.OAK_PLANKS.defaultBlockState());
                    // Force both planners through the three-block entrance.
                    for (final Direction side : new Direction[] {Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST}) {
                        level.setBlockAndUpdate(front.relative(side), Blocks.BEDROCK.defaultBlockState());
                    }
                });
                context.waitFor(client -> client.level.getBlockState(outer).is(Blocks.OAK_PLANKS)
                        && client.level.getBlockState(front.west()).is(Blocks.BEDROCK));
                context.runOnClient(client -> {
                    hitBedSurface = false;
                    checkingDoubleRaycast = raycast;
                    set(breaker, "double-mine", true);
                    set(breaker, "same-tool-only", false);
                    set(breaker, "break-raycast", raycast);
                    modules.setEnabled(breaker, true);
                });
                context.waitFor(client -> outer.equals(breaks.target(breaker))
                        && front.equals(breaks.secondaryTarget(breaker)) && breaks.secondaryProgress() > 0
                        && client.level.getBlockState(outer).is(Blocks.OAK_PLANKS), 15);
                context.runOnClient(client -> {
                    if (!client.level.getBlockState(front).is(Blocks.OAK_PLANKS)) {
                        throw new AssertionError("The secondary block broke before the first block");
                    }
                });
                context.waitFor(client -> client.level.isEmptyBlock(outer)
                        && client.level.getBlockState(front).is(Blocks.OAK_PLANKS), 20);
                context.waitFor(client -> inner.equals(breaks.target(breaker))
                        && bed.equals(breaks.secondaryTarget(breaker)) && breaks.secondaryProgress() > 0
                        && client.level.getBlockState(inner).is(Blocks.OAK_PLANKS), 30);
                context.waitFor(client -> client.level.isEmptyBlock(inner)
                        && client.level.getBlockState(bed).is(Blocks.BED.red()), 20);
                world.getServer().waitFor(server -> server.overworld().isEmptyBlock(outer)
                        && server.overworld().isEmptyBlock(front) && server.overworld().isEmptyBlock(inner)
                        && server.overworld().isEmptyBlock(bed) && server.overworld().isEmptyBlock(bed.south())
                        && server.overworld().getBlockState(front.west()).is(Blocks.BEDROCK), 30);
                context.runOnClient(client -> {
                    modules.setEnabled(breaker, false);
                    if (raycast && !hitBedSurface) {
                        throw new AssertionError("Double mine did not finish on the visible bed surface");
                    }
                    checkingDoubleRaycast = false;
                });
            }

            checkEnchantedDoubleMine(context, world, breaker, bed);
            defend(context, world, bed, Blocks.WOOL.white(), Blocks.OAK_PLANKS, Blocks.BEDROCK);
            context.runOnClient(client -> {
                checkingDoubleRaycast = true;
                modules.setEnabled(breaker, true);
            });
            context.waitFor(client -> front.equals(breaks.target(breaker))
                    && inner.equals(breaks.secondaryTarget(breaker)) && breaks.secondaryProgress() > 0
                    && client.level.getBlockState(front).is(Blocks.WOOL.white()), 10);
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                    && server.overworld().isEmptyBlock(inner) && server.overworld().isEmptyBlock(bed)
                    && server.overworld().isEmptyBlock(bed.south()), 35);
            context.runOnClient(client -> modules.setEnabled(breaker, false));

            checkDoubleMineTools(context, world, breaker, bed);

            defend(context, world, bed, Blocks.OAK_PLANKS, Blocks.TNT, Blocks.BEDROCK);
            context.runOnClient(client -> modules.setEnabled(breaker, true));
            context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() >= 0.5F
                    && client.level.getBlockState(front).is(Blocks.OAK_PLANKS), 15);
            context.runOnClient(client -> {
                if (!client.level.getBlockState(inner).is(Blocks.TNT) || breaks.secondaryTarget(breaker) != null) {
                    throw new AssertionError("An instant secondary block must wait until it is visible");
                }
            });
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                    && server.overworld().isEmptyBlock(inner) && server.overworld().isEmptyBlock(bed)
                    && server.overworld().isEmptyBlock(bed.south()), 35);
            context.runOnClient(client -> {
                modules.setEnabled(breaker, false);
                checkingDoubleRaycast = false;
                if (missedDoubleRaycast) {
                    throw new AssertionError("Double mine must keep aiming at a visible block");
                }
            });

            defend(context, world, bed, Blocks.OAK_PLANKS, Blocks.OAK_PLANKS, Blocks.BEDROCK);
            final CloseTunnel cover = new CloseTunnel(breaker, front);
            context.runOnClient(client -> {
                EventManager.getInstance().register(cover);
                modules.setEnabled(breaker, true);
            });
            try {
                context.waitFor(client -> inner.equals(breaks.secondaryTarget(breaker))
                        && breaks.secondaryProgress() > 0, 15);
                context.waitFor(client -> client.level.getBlockState(front).is(Blocks.BEDROCK)
                        && !breaks.isBreaking(), 25);
                context.waitTicks(15);
                world.getServer().runOnServer(server -> {
                    if (!server.overworld().getBlockState(inner).is(Blocks.OAK_PLANKS)
                            || !server.overworld().getBlockState(bed).is(Blocks.BED.red())) {
                        throw new AssertionError("A new obstruction must prevent finishing the secondary block");
                    }
                });
            } finally {
                context.runOnClient(client -> EventManager.getInstance().unregister(cover));
            }
        } finally {
            context.runOnClient(client -> {
                modules.setEnabled(breaker, false);
                checkingDoubleRaycast = false;
                setting(breaker, "same-tool-only").reset();
                setting(breaker, "double-mine").reset();
                setting(breaker, "break-raycast").reset();
                client.level.setBlock(front, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE);
            });
            world.getServer().runOnServer(server -> {
                for (final BlockPos pos : BlockPos.betweenClosed(bed.offset(-1, -1, -3), bed.offset(1, 1, 2))) {
                    server.overworld().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            });
        }
    }

    private void checkDoubleMineTools(ClientGameTestContext context, TestSingleplayerContext world,
                                      Breaker breaker, BlockPos bed) {
        final ModuleManager modules = ModuleManager.getInstance();
        final BlockPos front = bed.north(2);
        final BlockPos inner = bed.north();
        defend(context, world, bed, Blocks.STONE, Blocks.OAK_PLANKS, Blocks.BEDROCK);
        context.runOnClient(client -> modules.setEnabled(breaker, true));
        context.waitFor(client -> front.equals(breaks.target(breaker))
                && inner.equals(breaks.secondaryTarget(breaker)) && breaks.secondaryProgress() > 0
                && client.level.getBlockState(front).is(Blocks.STONE), 15);
        world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getMainHandItem()
                .is(Items.DIAMOND_PICKAXE) && !server.overworld().isEmptyBlock(front), 4);
        context.waitFor(client -> client.level.isEmptyBlock(front)
                && client.level.getBlockState(inner).is(Blocks.OAK_PLANKS), 20);
        // A fresh start with the axe takes eight hits. The second block should already be nearly done.
        context.waitFor(client -> inner.equals(breaks.target(breaker)) && breaks.progress() > 0.6F, 4);
        world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getMainHandItem()
                .is(Items.DIAMOND_AXE) && server.overworld().isEmptyBlock(inner), 6);
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed)
                && server.overworld().isEmptyBlock(bed.south()), 25);
        context.runOnClient(client -> {
            modules.setEnabled(breaker, false);
            if (!setting(breaker, "same-tool-only").isVisible()) {
                throw new AssertionError("Double Mine should show Same Tool Only");
            }
            setting(breaker, "same-tool-only").reset();
        });

        checkSingleLayer(context, world, breaker, bed, 2);
        for (final Block next : new Block[]{Blocks.OAK_PLANKS, Blocks.COBBLESTONE}) {
            defend(context, world, bed, Blocks.STONE, next, Blocks.BEDROCK);
            context.runOnClient(client -> modules.setEnabled(breaker, true));
            context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() >= 0.3F, 15);
            context.runOnClient(client -> {
                final BlockPos second = breaks.secondaryTarget(breaker);
                if (next == Blocks.COBBLESTONE ? !inner.equals(second) : second != null) {
                    throw new AssertionError("Unexpected pairing for stone and " + next);
                }
            });
            world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                    && server.overworld().isEmptyBlock(inner) && server.overworld().isEmptyBlock(bed)
                    && server.overworld().isEmptyBlock(bed.south()), 55);
            context.runOnClient(client -> modules.setEnabled(breaker, false));
        }

        // The second break must keep its start tick when the stairs leave water instead of air.
        defend(context, world, bed, Blocks.OAK_STAIRS, Blocks.OAK_PLANKS, Blocks.BEDROCK);
        final BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BlockStateProperties.WATERLOGGED, true);
        world.getServer().runOnServer(server -> server.overworld().setBlock(front, stairs,
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
        context.waitFor(client -> client.level.getBlockState(front) == stairs);
        context.runOnClient(client -> modules.setEnabled(breaker, true));
        context.waitFor(client -> inner.equals(breaks.secondaryTarget(breaker)), 15);
        context.waitFor(client -> client.level.getBlockState(front).is(Blocks.WATER), 15);
        context.waitFor(client -> inner.equals(breaks.target(breaker)) && breaks.progress() > 0.6F, 4);
        world.getServer().runOnServer(server -> server.overworld().setBlockAndUpdate(front, Blocks.AIR.defaultBlockState()));
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(inner)
                && server.overworld().isEmptyBlock(bed), 30);
        context.runOnClient(client -> modules.setEnabled(breaker, false));
        context.runOnClient(client -> set(breaker, "same-tool-only", false));
    }

    private void checkEnchantedDoubleMine(ClientGameTestContext context, TestSingleplayerContext world,
                                          Breaker breaker, BlockPos bed) {
        final BlockPos front = bed.north(2);
        final BlockPos inner = bed.north();
        // Check the first swap without a leftover single-break cooldown to hide the sync delay.
        world.getServer().runOnServer(server -> {
            final ItemStack pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
            pickaxe.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(Enchantments.EFFICIENCY), 5);
            world.getConnection().getServerPlayer().getInventory().setItem(3, pickaxe);
        });
        context.waitFor(client -> client.player.getInventory().getItem(3).isEnchanted());
        defend(context, world, bed, Blocks.END_STONE, Blocks.SANDSTONE, Blocks.BEDROCK);
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, true));
        context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() > 0, 15);
        context.runOnClient(client -> {
            if (breaks.secondaryTarget(breaker) != null || !client.level.getBlockState(inner).is(Blocks.SANDSTONE)) {
                throw new AssertionError("Efficiency V must not start hidden sandstone");
            }
        });
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(front)
                && server.overworld().isEmptyBlock(inner) && server.overworld().isEmptyBlock(bed), 45);
        context.runOnClient(client -> ModuleManager.getInstance().setEnabled(breaker, false));
        world.getServer().runOnServer(server -> world.getConnection().getServerPlayer().getInventory()
                .setItem(3, new ItemStack(Items.DIAMOND_PICKAXE)));
    }

    private void checkLegit(ClientGameTestContext context, TestSingleplayerContext world, Breaker breaker, BlockPos bed) {
        context.waitFor(client -> bed.north(2).equals(breaks.target(breaker)) && breaks.progress() >= 0.4F, 16);
        context.runOnClient(client -> {
            if (breaks.progress() >= 1 || !rotations.owns(breaker) || rotations.silentRotation() == null
                    || Math.abs(client.player.getYRot() + 8) > 0.1F
                    || !client.player.getMainHandItem().is(Items.NETHERITE_SWORD)) {
                throw new AssertionError("Breaking must aim silently and keep the sword visible");
            }
        });
        world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getMainHandItem().is(Items.SHEARS), 5);
        context.takeScreenshot("breaker-legit");
        context.waitFor(client -> bed.north().equals(breaks.target(breaker)), 12);
        world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getMainHandItem()
                .is(Items.DIAMOND_AXE), 10);
        context.waitFor(client -> bed.equals(breaks.target(breaker)), 25);
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(bed.north(2))
                && server.overworld().isEmptyBlock(bed.north())
                && server.overworld().isEmptyBlock(bed) && server.overworld().isEmptyBlock(bed.south())
                && server.overworld().getBlockState(bed.above()).is(Blocks.OBSIDIAN)
                && world.getConnection().getServerPlayer().getInventory().getSelectedSlot() == 0, 25);
    }

    private void checkInterruptions(ClientGameTestContext context, TestSingleplayerContext world, Breaker breaker,
                                    AutoTool autoTool, BlockPos front) {
        final TestInput input = context.getInput();
        input.pressKey(options -> options.keyHotbarSlots[4]);
        input.lookAt(130, -20);
        context.waitFor(client -> client.player.getMainHandItem().is(Items.SHIELD));
        context.runOnClient(client -> set(breaker, "targets", Set.of(Breaker.Target.BEDS)));
        context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() > 0, 15);
        final Input forward = new Input(true, false, false, false, false, false, false);
        context.runOnClient(client -> {
            if (!PlacementManager.canUse(client, client.player)) {
                throw new AssertionError("A managed break must allow an emergency placement request");
            }
            if (rotations.movementInput(client.player.input, forward).equals(forward)) {
                throw new AssertionError("Silent aim should correct movement when looking away");
            }
            set(breaker, "movement-fix", false);
        });
        context.waitFor(client -> rotations.owns(breaker)
                && rotations.movementInput(client.player.input, forward).equals(forward), 5);

        final double startX = context.computeOnClient(client -> client.player.getX());
        final float progress = context.computeOnClient(client -> breaks.progress());
        // Stay in the same lane so walking around the defense doesn't change the planned route.
        input.holdKey(options -> options.keyShift);
        input.holdKey(options -> options.keyLeft);
        try {
            context.waitTicks(3);
            context.runOnClient(client -> {
                if (client.player.getX() == startX || !front.equals(breaks.target(breaker))
                        || breaks.progress() <= progress) {
                    throw new AssertionError("A changing look while walking must not restart the same break");
                }
            });
        } finally {
            input.releaseKey(options -> options.keyLeft);
            input.releaseKey(options -> options.keyShift);
        }

        input.holdKey(options -> options.keyUse);
        try {
            context.waitFor(client -> client.player.isUsingItem() && !client.gameMode.isDestroying()
                    && !breaks.isBreaking() && !rotations.owns(breaker), 10);
            world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getUseItem().is(Items.SHIELD), 10);
        } finally {
            input.releaseKey(options -> options.keyUse);
        }
        context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() > 0, 10);

        final Rival rival = new Rival(autoTool, front.above());
        context.runOnClient(client -> EventManager.getInstance().register(rival));
        try {
            context.waitFor(client -> rival.pos().equals(breaks.target(rival.owner())) && breaks.progress() > 0, 10);
            context.runOnClient(client -> {
                if (breaks.target(breaker) != null || !rotations.owns(rival.owner())) {
                    throw new AssertionError("Only the winning request may mine");
                }
            });
        } finally {
            context.runOnClient(client -> EventManager.getInstance().unregister(rival));
        }
        context.waitFor(client -> front.equals(breaks.target(breaker)) && breaks.progress() > 0, 10);
        context.runOnClient(client -> {
            ModuleManager.getInstance().setEnabled(breaker, false);
            if (breaks.isBreaking() || client.gameMode.isDestroying() || rotations.owns(breaker)) {
                throw new AssertionError("Disabling mid-break must release mining and rotation");
            }
        });
        world.getServer().waitFor(server -> world.getConnection().getServerPlayer().getMainHandItem().is(Items.SHIELD), 10);
    }

    private void checkTeamsAndAura(ClientGameTestContext context, TestSingleplayerContext world, Breaker breaker,
                                   BlockPos bed) {
        final int hostile = world.getServer().computeOnServer(server -> {
            final ServerPlayer player = world.getConnection().getServerPlayer();
            final Husk husk = new Husk(EntityTypes.HUSK, player.level());
            husk.setNoAi(true);
            husk.setPermanentlyInvulnerable(true);
            husk.snapTo(player.position().add(2, 0, 0));
            player.level().addFreshEntity(husk);
            return husk.getId();
        });
        context.waitFor(client -> client.level.getEntity(hostile) != null);
        final ModuleManager modules = ModuleManager.getInstance();
        final Aura aura = modules.find(Aura.class).orElseThrow();
        final PlayerTeam team = context.computeOnClient(client -> {
            final Scoreboard scoreboard = client.level.getScoreboard();
            final PlayerTeam own = scoreboard.addPlayerTeam("own");
            own.setPlayerPrefix(Component.literal("[VIP] R "));
            own.setColor(Optional.of(TeamColor.BLUE));
            scoreboard.addPlayerToTeam(client.player.getScoreboardName(), own);
            return own;
        });
        try {
            context.runOnClient(client -> {
                modules.setEnabled(aura, true);
                modules.setEnabled(breaker, true);
            });
            for (final Breaker.Mode mode : Breaker.Mode.values()) {
                context.runOnClient(client -> set(breaker, "mode", mode));
                context.waitTicks(3);
                context.runOnClient(client -> {
                    if (breaks.isBreaking() || !Aura.isTargeting() || !client.level.getBlockState(bed).is(Blocks.BED.red())) {
                        throw new AssertionError("A friendly bed must leave control to Aura in " + mode);
                    }
                });
            }
            context.runOnClient(client -> {
                set(breaker, "mode", Breaker.Mode.LEGIT);
                set(breaker, "teams", false);
            });
            context.waitFor(client -> bed.north(2).equals(breaks.target(breaker)) && breaks.progress() > 0, 12);
            context.runOnClient(client -> set(breaker, "prefer-aura", true));
            context.waitFor(client -> Aura.isTargeting() && !breaks.isBreaking() && !client.gameMode.isDestroying(), 5);
            context.runOnClient(client -> {
                team.setPlayerPrefix(Component.empty());
                set(breaker, "teams", true);
                set(breaker, "prefer-aura", false);
            });
            context.waitFor(client -> rotations.owns(breaker) && breaks.progress() > 0, 10);
            context.runOnClient(client -> team.setColor(Optional.of(TeamColor.RED)));
            context.waitFor(client -> Aura.isTargeting() && !breaks.isBreaking() && !client.gameMode.isDestroying(), 5);
            context.runOnClient(client -> {
                team.setColor(Optional.of(TeamColor.BLUE));
                set(breaker, "prefer-aura", true);
            });
            world.getServer().runOnServer(server -> server.overworld().getEntity(hostile).discard());
            context.waitFor(client -> rotations.owns(breaker) && breaks.progress() > 0, 12);
        } finally {
            context.runOnClient(client -> {
                modules.setEnabled(breaker, false);
                modules.setEnabled(aura, false);
                client.level.getScoreboard().removePlayerTeam(team);
            });
        }
    }

    private void defend(ClientGameTestContext context, TestSingleplayerContext world, BlockPos bed,
                        Block front, Block inner, Block shell) {
        world.getServer().runOnServer(server -> {
            final ServerLevel level = server.overworld();
            final BlockState state = Blocks.BED.red().defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            level.setBlock(bed, state.setValue(BlockStateProperties.BED_PART, BedPart.FOOT),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            level.setBlockAndUpdate(bed.south(), state.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
            level.setBlockAndUpdate(bed.north(2), front.defaultBlockState());
            level.setBlockAndUpdate(bed.north(), inner.defaultBlockState());
            level.setBlockAndUpdate(bed.north(2).above(), Blocks.OBSIDIAN.defaultBlockState());
            // Close all other approaches to the inner block and both bed halves.
            for (int i = -1; i <= 1; i++) {
                final BlockPos pos = bed.south(i);
                level.setBlockAndUpdate(pos.below(), shell.defaultBlockState());
                level.setBlockAndUpdate(pos.above(), shell.defaultBlockState());
                level.setBlockAndUpdate(pos.west(), shell.defaultBlockState());
                level.setBlockAndUpdate(pos.east(), shell.defaultBlockState());
            }
            level.setBlockAndUpdate(bed.south(2), shell.defaultBlockState());
        });
        context.waitFor(client -> client.level.getBlockState(bed).is(Blocks.BED.red())
                && client.level.getBlockState(bed.north(2)).is(front)
                && client.level.getBlockState(bed.north()).is(inner)
                && client.level.getBlockState(bed.east()).is(shell)
                && client.level.getBlockState(bed.above()).is(shell));
    }

    private static Setting<?> setting(Breaker breaker, String id) {
        return breaker.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static <T> void set(Breaker breaker, String id, T value) {
        ((Setting<T>) setting(breaker, id)).set(value);
    }
}
