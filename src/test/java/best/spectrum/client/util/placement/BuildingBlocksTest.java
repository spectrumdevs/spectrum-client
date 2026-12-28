/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildingBlocksTest {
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
            assertEquals(3, BuildingBlocks.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, true));

            inventory.setItem(3, ItemStack.EMPTY);
            assertEquals(Inventory.SLOT_OFFHAND,
                    BuildingBlocks.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, true));
            assertEquals(mode == Mode.NONE ? Inventory.NOT_FOUND_INDEX : 4,
                    BuildingBlocks.blockSlot(inventory, mode, stack -> stack.getItem() instanceof BlockItem, false));
            assertEquals(3, inventory.getSelectedSlot());
            assertTrue(inventory.getItem(Inventory.SLOT_OFFHAND).is(Items.COBBLESTONE));
        }
    }

    @Test
    void selectsStableFullBlocks() {
        assertTrue(BuildingBlocks.isBuildingBlock(Items.STONE, EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertFalse(BuildingBlocks.isBuildingBlock(Items.STONE_SLAB, EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertFalse(BuildingBlocks.isBuildingBlock(Items.SAND, EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }
}
