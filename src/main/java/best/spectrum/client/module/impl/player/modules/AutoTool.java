/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.mutable.MutableDouble;

import java.util.function.BooleanSupplier;

public final class AutoTool extends Module {
    private final EnumSetting<Mode> swap = EnumSetting.builder("swap", Mode.class)
            .description("Select the tool normally or keep your current item visible while mining")
            .defaultValue(Mode.SILENT)
            .build();

    public AutoTool() {
        super("AutoTool", "Select the best hotbar tool for the block you mine");
        addSettings(swap);
    }

    public boolean mine(Minecraft minecraft, BlockPos pos, BooleanSupplier action) {
        final LocalPlayer player = minecraft.player;
        if (player.isSpectator() || player.getAbilities().instabuild) return action.getAsBoolean();

        final BlockState state = minecraft.level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(minecraft.level, pos) < 0) return action.getAsBoolean();

        final Inventory inventory = player.getInventory();
        final int slot = bestSlot(inventory, state);
        if (slot == inventory.getSelectedSlot()) return action.getAsBoolean();

        return HotbarManager.getInstance().use(this, inventory, slot, swap.get(), false,
                minecraft.gameMode::isDestroying, () -> {
                    // Vanilla only syncs the slot on continuation, too late for instant breaks.
                    ((MultiPlayerGameModeInvoker) minecraft.gameMode).spectrum$ensureHasSentCarriedItem();
                    return action.getAsBoolean();
                });
    }

    public boolean keepTool(Minecraft minecraft) {
        // Swapping hands bypasses vanilla's usual slot sync before an interaction.
        return swap.get() == Mode.SILENT && minecraft.options.keyAttack.isDown()
                && minecraft.gui.screen() == null && !minecraft.player.isUsingItem()
                && ((KeyMappingAccessor) minecraft.options.keySwapOffhand).spectrum$pendingClicks() == 0;
    }

    static int bestSlot(Inventory inventory, BlockState state) {
        final int selected = inventory.getSelectedSlot();
        int best = selected;
        boolean harvests = canHarvest(inventory.getSelectedItem(), state);
        double speed = miningSpeed(inventory.getSelectedItem(), state);
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            final ItemStack stack = inventory.getItem(slot);
            if (slot == selected || stack.isEmpty() || stack.isBroken()) continue;

            final boolean correct = canHarvest(stack, state);
            final double candidate = miningSpeed(stack, state);
            if (correct && !harvests || correct == harvests && candidate > speed) {
                best = slot;
                harvests = correct;
                speed = candidate;
            }
        }
        return best;
    }

    private static boolean canHarvest(ItemStack stack, BlockState state) {
        return !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
    }

    private static double miningSpeed(ItemStack stack, BlockState state) {
        final float speed = stack.getDestroySpeed(state);
        if (speed <= 1) return speed;

        final MutableDouble efficiency = new MutableDouble();
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.MINING_EFFICIENCY)) {
                efficiency.add(modifier.amount());
            }
        });
        return speed + efficiency.doubleValue();
    }
}
