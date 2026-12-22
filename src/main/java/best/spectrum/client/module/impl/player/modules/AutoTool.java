/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.BlockInteractionEvent;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.apache.commons.lang3.mutable.MutableDouble;

import java.util.function.BooleanSupplier;

public final class AutoTool extends Module {
    private static final Identifier EFFICIENCY = Identifier.withDefaultNamespace("enchantment.efficiency/mainhand");

    private final EnumSetting<Mode> swap = EnumSetting.builder("swap", Mode.class)
            .description("Select the tool normally or keep your current item visible while mining")
            .defaultValue(Mode.SILENT)
            .build();
    private final IntSetting tickDelay = IntSetting.builder("tick-delay")
            .description("Ticks to wait after switching tools before mining")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .build();

    private int toolSlot = Inventory.NOT_FOUND_INDEX;
    private int readyTick;

    public AutoTool() {
        super("AutoTool", "Select the best hotbar tool for the block you mine");
        addSettings(swap, tickDelay);
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onBlockInteraction(BlockInteractionEvent event) {
        if (event.action() == BlockInteractionEvent.Action.USE) return;
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer player = minecraft.player;
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || player.isSpectator() || player.getAbilities().instabuild) {
            toolSlot = Inventory.NOT_FOUND_INDEX;
            return;
        }

        final BlockPos pos = hit.getBlockPos();
        final BlockState state = minecraft.level.getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(minecraft.level, pos) < 0) {
            toolSlot = Inventory.NOT_FOUND_INDEX;
            return;
        }

        final Inventory inventory = player.getInventory();
        final int slot = bestSlot(inventory, state);
        if (toolSlot == Inventory.NOT_FOUND_INDEX && slot == inventory.getSelectedSlot()) return;

        if (!ready(inventory.getSelectedSlot(), slot, player.tickCount)
                || hasStaleEfficiency(player.getAttribute(Attributes.MINING_EFFICIENCY), inventory.getItem(slot), state)) {
            // Cancel before startAttack can swing, but send the tool selection now.
            event.cancel();
            mine(minecraft, () -> true);
        }
    }

    boolean ready(int selected, int slot, int tick) {
        if (toolSlot != slot) {
            toolSlot = slot;
            readyTick = slot == selected ? tick : tick + tickDelay.get();
        }
        return tick >= readyTick;
    }

    // The slot changes immediately, but the server syncs the main-hand Efficiency bonus separately.
    static boolean hasStaleEfficiency(AttributeInstance attribute, ItemStack tool, BlockState state) {
        final AttributeModifier applied = attribute.getModifier(EFFICIENCY);
        return applied != null && tool.getDestroySpeed(state) > 1 && applied.amount() > efficiency(tool);
    }

    public boolean mine(Minecraft minecraft, BooleanSupplier action) {
        if (toolSlot == Inventory.NOT_FOUND_INDEX) return action.getAsBoolean();
        final Inventory inventory = minecraft.player.getInventory();
        final MultiPlayerGameModeInvoker gameMode = (MultiPlayerGameModeInvoker) minecraft.gameMode;
        if (toolSlot == inventory.getSelectedSlot()) {
            gameMode.spectrum$ensureHasSentCarriedItem();
            return action.getAsBoolean();
        }

        // Minecraft sends the swing after the mining call, even on an instant or final break.
        final boolean success = HotbarManager.getInstance().use(this, inventory, toolSlot, swap.get(), false,
                () -> true, () -> {
                    gameMode.spectrum$ensureHasSentCarriedItem();
                    return action.getAsBoolean();
                });
        if (!success) {
            toolSlot = Inventory.NOT_FOUND_INDEX;
        }
        return success;
    }

    public boolean keepTool(Minecraft minecraft) {
        if (toolSlot == Inventory.NOT_FOUND_INDEX) return false;
        // Swapping hands bypasses vanilla's usual slot sync before an interaction.
        if (!minecraft.options.keyAttack.isDown() || minecraft.gui.screen() != null || minecraft.player.isUsingItem()
                || minecraft.hitResult == null || minecraft.hitResult.getType() != HitResult.Type.BLOCK
                || ((KeyMappingAccessor) minecraft.options.keySwapOffhand).spectrum$pendingClicks() > 0) {
            toolSlot = Inventory.NOT_FOUND_INDEX;
            return false;
        }
        return swap.get() == Mode.SILENT;
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        toolSlot = Inventory.NOT_FOUND_INDEX;
    }

    @Override
    protected void onDisable() {
        toolSlot = Inventory.NOT_FOUND_INDEX;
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
        return speed <= 1 ? speed : speed + efficiency(stack);
    }

    private static double efficiency(ItemStack stack) {
        final MutableDouble efficiency = new MutableDouble();
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.MINING_EFFICIENCY)) {
                efficiency.add(modifier.amount());
            }
        });
        return efficiency.doubleValue();
    }
}
