/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

public final class BuildingBlocks {
    private BuildingBlocks() {
    }

    public static int find(LocalPlayer player, Mode swap) {
        return find(player, swap, stack -> true);
    }

    public static int find(LocalPlayer player, Mode swap, Predicate<ItemStack> allowed) {
        final Inventory inventory = player.getInventory();
        final Predicate<ItemStack> usable = stack -> allowed.test(stack)
                && isBuildingBlock(stack.getItem(), player.level(), player.blockPosition())
                && !player.getCooldowns().isOnCooldown(stack)
                && stack.isItemEnabled(player.level().enabledFeatures());
        return blockSlot(inventory, swap, usable, PlacementManager.canUseOffhand(player));
    }

    static int blockSlot(Inventory inventory, Mode swap, Predicate<ItemStack> usable, boolean offhand) {
        // Try both hands in vanilla order before making an automatic hotbar selection.
        final int held = HotbarManager.find(inventory, Mode.NONE, usable, offhand);
        if (held >= 0 || swap == Mode.NONE) return held;
        return HotbarManager.find(inventory, swap, usable, false);
    }

    static boolean isBuildingBlock(Item candidate, BlockGetter world, BlockPos pos) {
        if (!(candidate instanceof BlockItem item) || item.getBlock() instanceof FallingBlock) return false;
        final BlockState state = item.getBlock().defaultBlockState();
        return !state.hasBlockEntity() && state.isCollisionShapeFullBlock(world, pos)
                && (!(world instanceof Level level) || state.getMenuProvider(level, pos) == null);
    }
}
