/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.TestInput;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public final class AutoToolMiningTest implements FabricClientGameTest {
    private enum Start {
        EQUIPPED, HOTKEY, SILENT
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final BlockPos first = world.getServer().computeOnServer(server -> {
                final ServerPlayer player = world.getConnection().getServerPlayer();
                final Holder<Enchantment> efficiency = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                        .getOrThrow(Enchantments.EFFICIENCY);
                final ItemStack shovel = new ItemStack(Items.DIAMOND_SHOVEL);
                final ItemStack pickaxe = new ItemStack(Items.NETHERITE_PICKAXE);
                shovel.enchant(efficiency, 5);
                pickaxe.enchant(efficiency, 5);
                player.getInventory().setItem(0, new ItemStack(Items.APPLE));
                player.getInventory().setItem(1, shovel);
                player.getInventory().setItem(2, pickaxe);
                player.getInventory().setItem(3, new ItemStack(Items.IRON_SPEAR));
                player.getInventory().setItem(4, new ItemStack(Items.SHIELD));
                player.getInventory().setItem(5, new ItemStack(Items.NETHERITE_SWORD));
                player.addEffect(new MobEffectInstance(MobEffects.HASTE, 1200, 1));
                return player.blockPosition().above().south();
            });
            context.waitFor(client -> client.player.getInventory().getItem(3).is(Items.IRON_SPEAR)
                    && client.player.hasEffect(MobEffects.HASTE));
            context.getInput().lookAt(0, 0);
            final ModuleManager modules = ModuleManager.getInstance();
            final AutoTool tool = modules.find(AutoTool.class).orElseThrow();
            final IntSetting delay = (IntSetting) tool.groups().stream().flatMap(group -> group.settings().stream())
                    .filter(setting -> setting.id().equals("tick-delay")).findFirst().orElseThrow();
            @SuppressWarnings("unchecked")
            final EnumSetting<Mode> swap = (EnumSetting<Mode>) tool.groups().stream()
                    .flatMap(group -> group.settings().stream())
                    .filter(setting -> setting.id().equals("swap")).findFirst().orElseThrow();
            try {
                context.runOnClient(client -> modules.setEnabled(tool, false));
                mineRow(context, world, first, 1);
                context.runOnClient(client -> modules.setEnabled(tool, true));
                mineRow(context, world, first, 0);
                mineRow(context, world, first, 3);

                checkInterruptedBreak(context, world, first, delay);
                for (final Block block : new Block[]{Blocks.STONE, Blocks.DEEPSLATE}) {
                    checkCooldown(context, world, first, block, Start.EQUIPPED);
                    context.runOnClient(client -> {
                        delay.reset();
                        modules.setEnabled(tool, false);
                    });
                    final int manual = checkCooldown(context, world, first, block, Start.HOTKEY);
                    context.runOnClient(client -> modules.setEnabled(tool, true));
                    final int silent = checkCooldown(context, world, first, block, Start.SILENT);
                    if (silent != manual) {
                        throw new AssertionError(block + " took " + silent + " ticks silently and " + manual + " manually");
                    }
                }
                checkInstantSwap(context, world, first);
                checkAimGap(context, world, first);
                checkControls(context, world, first, swap);
            } finally {
                context.getInput().releaseKey(options -> options.keyAttack);
                context.runOnClient(client -> {
                    modules.setEnabled(tool, false);
                    delay.reset();
                    swap.reset();
                });
            }
        }
    }

    private void mineRow(ClientGameTestContext context, TestSingleplayerContext world, BlockPos first, int slot) {
        final TestInput input = context.getInput();
        final boolean manual = slot == 1;
        input.pressKey(options -> options.keyHotbarSlots[slot]);
        world.getServer().runOnServer(server -> {
            for (int i = 0; i < 4; i++) {
                final BlockPos pos = first.south(i);
                final Block block = i % 2 == 0 ? Blocks.SAND : Blocks.STONE;
                server.overworld().setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                server.overworld().setBlockAndUpdate(pos, block.defaultBlockState());
            }
        });
        context.waitFor(client -> client.level.getBlockState(first).is(Blocks.SAND)
                && client.level.getBlockState(first.south(3)).is(Blocks.STONE)
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == (manual ? 26 : 0));
        input.holdKey(options -> options.keyAttack);
        context.waitFor(client -> client.level.isEmptyBlock(first), manual ? 1 : 7);
        for (int i = 1; i < 4; i++) {
            final int nextSlot = 1 + i % 2;
            if (manual) {
                input.pressKey(options -> options.keyHotbarSlots[nextSlot]);
            } else {
                context.waitTick();
            }
            final BlockPos pos = first.south(i);
            context.runOnClient(client -> {
                if (!client.level.isEmptyBlock(pos)
                        || client.player.getInventory().getSelectedSlot() != (manual ? nextSlot : slot)) {
                    throw new AssertionError("Expected one instant break per tick at " + pos + " from slot " + slot);
                }
            });
        }
        input.releaseKey(options -> options.keyAttack);
        world.getServer().waitFor(server -> {
            final Inventory inventory = world.getConnection().getServerPlayer().getInventory();
            for (int i = 0; i < 4; i++) {
                if (!server.overworld().isEmptyBlock(first.south(i))) return false;
            }
            return inventory.getSelectedSlot() == (manual ? 2 : slot);
        }, 12);
    }

    private void checkInterruptedBreak(ClientGameTestContext context, TestSingleplayerContext world,
                                       BlockPos first, IntSetting delay) {
        final TestInput input = context.getInput();
        world.getServer().runOnServer(server -> {
            world.getConnection().getServerPlayer().removeEffect(MobEffects.HASTE);
            server.overworld().setBlockAndUpdate(first, Blocks.OBSIDIAN.defaultBlockState());
        });
        context.waitFor(client -> !client.player.hasEffect(MobEffects.HASTE)
                && client.level.getBlockState(first).is(Blocks.OBSIDIAN));
        input.holdKey(options -> options.keyAttack);
        context.waitTicks(2);
        if (!context.computeOnClient(client -> client.gameMode.isDestroying())) {
            throw new AssertionError("A spear should not prevent mining obsidian with the pickaxe");
        }
        input.releaseKey(options -> options.keyAttack);
        context.waitTick();
        if (context.computeOnClient(client -> client.gameMode.isDestroying())) {
            throw new AssertionError("Releasing attack with a visible spear must stop the break");
        }

        context.runOnClient(client -> delay.set(2));
        input.holdKey(options -> options.keyAttack);
        context.waitTicks(2);
        if (context.computeOnClient(client -> client.gameMode.isDestroying())) {
            throw new AssertionError("The configured tool delay should apply before mining");
        }
        context.waitTick();
        if (!context.computeOnClient(client -> client.gameMode.isDestroying())) {
            throw new AssertionError("Resuming the same block after a swap delay needs a new start");
        }
        input.pressKey(options -> options.keySwapOffhand);
        input.releaseKey(options -> options.keyAttack);
        world.getServer().waitFor(server -> {
            final ServerPlayer player = world.getConnection().getServerPlayer();
            return player.getOffhandItem().is(Items.IRON_SPEAR)
                    && player.getInventory().getItem(2).is(Items.NETHERITE_PICKAXE);
        }, 10);
    }

    private int checkCooldown(ClientGameTestContext context, TestSingleplayerContext world, BlockPos first,
                              Block block, Start start) {
        final TestInput input = context.getInput();
        final int slot = start == Start.EQUIPPED ? 2 : 5;
        input.pressKey(options -> options.keyHotbarSlots[slot]);
        world.getServer().runOnServer(server -> {
            server.overworld().setBlockAndUpdate(first, block.defaultBlockState());
            server.overworld().setBlockAndUpdate(first.south(), block.defaultBlockState());
            server.overworld().setBlockAndUpdate(first.south(2), block.defaultBlockState());
            server.overworld().setBlockAndUpdate(first.south(3), Blocks.DIRT.defaultBlockState());
        });
        context.waitFor(client -> client.level.getBlockState(first).is(block)
                && client.level.getBlockState(first.south(3)).is(Blocks.DIRT)
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == (slot == 2 ? 26 : 0));
        input.holdKey(options -> options.keyAttack);
        if (start == Start.HOTKEY) {
            input.pressKey(options -> options.keyHotbarSlots[2]);
        }
        final int opening = context.waitFor(client -> client.level.isEmptyBlock(first), 8)
                + (start == Start.HOTKEY ? 1 : 0);
        final int second = context.waitFor(client -> client.level.isEmptyBlock(first.south()), 12);
        final int third = context.waitFor(client -> client.level.isEmptyBlock(first.south(2)), 12);
        if (start == Start.HOTKEY) {
            input.pressKey(options -> options.keyHotbarSlots[1]);
        }
        final int dirt = context.waitFor(client -> client.level.isEmptyBlock(first.south(3)), 10)
                + (start == Start.HOTKEY ? 1 : 0);
        input.releaseKey(options -> options.keyAttack);

        // A held click needs five cooldown ticks and a start before the next block's hits.
        final int hits = block == Blocks.STONE ? 2 : 3;
        if (opening < hits || start == Start.EQUIPPED && opening != hits
                || second != hits + 6 || third != hits + 6 || dirt != 6) {
            throw new AssertionError(start + " " + block + " intervals " + opening + ", " + second + ", "
                    + third + ", " + dirt);
        }
        final int expectedSlot = start == Start.HOTKEY ? 1 : slot;
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(first)
                && server.overworld().isEmptyBlock(first.south()) && server.overworld().isEmptyBlock(first.south(2))
                && server.overworld().isEmptyBlock(first.south(3))
                && world.getConnection().getServerPlayer().getInventory().getSelectedSlot() == expectedSlot, 12);
        return opening;
    }

    private void checkInstantSwap(ClientGameTestContext context, TestSingleplayerContext world, BlockPos first) {
        final TestInput input = context.getInput();
        input.pressKey(options -> options.keyHotbarSlots[2]);
        world.getServer().runOnServer(server -> {
            world.getConnection().getServerPlayer().getInventory().setItem(1, new ItemStack(Items.DIAMOND_SHOVEL));
            server.overworld().setBlockAndUpdate(first, Blocks.SNOW_BLOCK.defaultBlockState());
        });
        context.waitFor(client -> client.level.getBlockState(first).is(Blocks.SNOW_BLOCK)
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == 26
                && !client.player.getInventory().getItem(1).isEnchanted());
        input.holdKeyFor(options -> options.keyAttack, 1);
        if (!context.computeOnClient(client -> client.level.isEmptyBlock(first))) {
            throw new AssertionError("A plain diamond shovel breaks snow instantly even after an Efficiency V pickaxe");
        }
        world.getServer().waitFor(server -> server.overworld().isEmptyBlock(first)
                && world.getConnection().getServerPlayer().getInventory().getSelectedSlot() == 2, 12);
    }

    private void checkAimGap(ClientGameTestContext context, TestSingleplayerContext world, BlockPos first) {
        final TestInput input = context.getInput();
        input.pressKey(options -> options.keyHotbarSlots[5]);
        world.getServer().runOnServer(server ->
                server.overworld().setBlockAndUpdate(first, Blocks.OBSIDIAN.defaultBlockState()));
        context.waitFor(client -> client.level.getBlockState(first).is(Blocks.OBSIDIAN)
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == 0);
        input.holdKey(options -> options.keyAttack);
        context.waitFor(client -> client.gameMode.isDestroying()
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == 26, 10);
        input.lookAt(0, -85);
        context.waitTicks(4);
        world.getServer().runOnServer(server -> {
            final ServerPlayer player = world.getConnection().getServerPlayer();
            if (!player.getMainHandItem().is(Items.NETHERITE_PICKAXE)) {
                throw new AssertionError("A gap between blocks while holding attack restored the sword");
            }
        });
        if (context.computeOnClient(client -> client.gameMode.isDestroying())) {
            throw new AssertionError("Looking away must stop the previous break");
        }
        input.lookAt(0, 0);
        context.waitTicks(2);
        context.runOnClient(client -> {
            if (!client.gameMode.isDestroying() || !client.player.getMainHandItem().is(Items.NETHERITE_SWORD)
                    || client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) != 26) {
                throw new AssertionError("Mining should resume with Efficiency V and the sword still visible");
            }
        });
        input.lookAt(0, -85);
        input.pressKey(options -> options.keyHotbarSlots[0]);
        world.getServer().waitFor(server ->
                world.getConnection().getServerPlayer().getMainHandItem().is(Items.APPLE), 10);
        input.releaseKey(options -> options.keyAttack);
        input.lookAt(0, 0);
    }

    private void checkControls(ClientGameTestContext context, TestSingleplayerContext world, BlockPos first,
                               EnumSetting<Mode> swap) {
        final TestInput input = context.getInput();
        input.pressKey(options -> options.keyHotbarSlots[4]);
        world.getServer().runOnServer(server ->
                server.overworld().setBlockAndUpdate(first, Blocks.OBSIDIAN.defaultBlockState()));
        context.waitFor(client -> client.level.getBlockState(first).is(Blocks.OBSIDIAN)
                && client.player.getAttributeValue(Attributes.MINING_EFFICIENCY) == 0);

        input.holdKey(options -> options.keyUse);
        try {
            context.waitFor(client -> client.player.isUsingItem(), 6);
            input.holdKeyFor(options -> options.keyAttack, 3);
            world.getServer().runOnServer(server -> {
                final ServerPlayer player = world.getConnection().getServerPlayer();
                if (!player.isUsingItem() || !player.getMainHandItem().is(Items.SHIELD)) {
                    throw new AssertionError("Holding attack must not interrupt shield use");
                }
            });
        } finally {
            input.releaseKey(options -> options.keyUse);
        }
        context.waitFor(client -> !client.player.isUsingItem());

        context.runOnClient(client -> swap.set(Mode.NONE));
        input.holdKeyFor(options -> options.keyAttack, 2);
        if (world.getServer().computeOnServer(server -> world.getConnection().getServerPlayer().getInventory()
                .getSelectedSlot()) != 4) {
            throw new AssertionError("None must leave the shield selected");
        }
        context.waitTick();
        context.runOnClient(client -> swap.set(Mode.NORMAL));
        input.holdKeyFor(options -> options.keyAttack, 2);
        context.waitTick();
        if (!context.computeOnClient(client -> client.player.getMainHandItem().is(Items.NETHERITE_PICKAXE))) {
            throw new AssertionError("Normal must leave the pickaxe selected");
        }
    }
}
