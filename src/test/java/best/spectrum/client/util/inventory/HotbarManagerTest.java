/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.inventory;

import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HotbarManagerTest {
    private final HotbarManager hotbar = new HotbarManager();
    private final Module first = new Module("First", "") {};
    private final Module second = new Module("Second", "") {};
    private final Inventory inventory = new Inventory(null, new EntityEquipment());

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void findsTheHeldItemBeforeOtherSlotsAndOnlyUsesOffhandWhenAllowed() {
        inventory.setItem(3, new ItemStack(Items.WATER_BUCKET));
        inventory.setItem(6, new ItemStack(Items.WATER_BUCKET));
        inventory.setItem(10, new ItemStack(Items.LADDER));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.LADDER));
        inventory.setSelectedSlot(6);
        assertEquals(6, HotbarManager.find(inventory, Mode.NORMAL, stack -> stack.is(Items.WATER_BUCKET), true));
        assertEquals(-1, HotbarManager.find(inventory, Mode.SILENT, stack -> stack.is(Items.LADDER), false));
        assertEquals(Inventory.SLOT_OFFHAND, HotbarManager.find(inventory, Mode.NORMAL, stack -> stack.is(Items.LADDER), true));
    }

    @Test
    void noneOnlyFindsItemsAlreadyInHandAndRechecksAfterManualInput() {
        inventory.setItem(3, new ItemStack(Items.WATER_BUCKET));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.LADDER));
        inventory.setSelectedSlot(3);
        final int slot = HotbarManager.find(inventory, Mode.NONE, stack -> stack.is(Items.WATER_BUCKET), true);
        assertEquals(3, slot);
        assertTrue(hotbar.use(first, inventory, slot, Mode.NONE, true, () -> true));
        assertTrue(hotbar.use(second, inventory, slot, Mode.NONE, false, () -> true));

        inventory.setSelectedSlot(5);
        assertEquals(-1, HotbarManager.find(inventory, Mode.NONE, stack -> stack.is(Items.WATER_BUCKET), true));
        assertFalse(hotbar.use(first, inventory, slot, Mode.NONE, true, () -> {
            throw new AssertionError("A stale plan must not select the old slot");
        }));
        assertEquals(-1, HotbarManager.find(inventory, Mode.NONE, stack -> stack.is(Items.LADDER), false));
        final int offhand = HotbarManager.find(inventory, Mode.NONE, stack -> stack.is(Items.LADDER), true);
        assertEquals(Inventory.SLOT_OFFHAND, offhand);
        assertTrue(hotbar.use(first, inventory, offhand, Mode.NONE, true, () -> true));
        hotbar.release(first);
        assertEquals(5, inventory.getSelectedSlot());
    }

    @Test
    void multiStepUseRestoresTheOriginalSlotAndRejectsOtherOwners() {
        inventory.setSelectedSlot(7);
        assertTrue(hotbar.use(first, inventory, 1, Mode.NORMAL, true, () -> true));
        assertEquals(1, inventory.getSelectedSlot());
        assertFalse(hotbar.use(second, inventory, 5, Mode.NORMAL, true, () -> true));
        assertTrue(hotbar.use(first, inventory, 2, Mode.NORMAL, true, () -> true));
        hotbar.release(second);
        assertEquals(2, inventory.getSelectedSlot());
        hotbar.release(first);
        assertEquals(7, inventory.getSelectedSlot());
    }

    @Test
    void honorsManualSelectionAndDisabledSwapBack() {
        hotbar.use(first, inventory, 3, Mode.NORMAL, true, () -> true);
        inventory.setSelectedSlot(5);
        hotbar.release(first);
        assertEquals(5, inventory.getSelectedSlot());
        hotbar.use(first, inventory, 7, Mode.NORMAL, false, () -> true);
        hotbar.release(first);
        assertEquals(7, inventory.getSelectedSlot());
    }

    @Test
    void rejectsInventorySlotsAndNestedSwitchesWithoutChangingTheHeldItem() {
        inventory.setSelectedSlot(6);
        assertFalse(hotbar.use(first, inventory, 9, Mode.NORMAL, true, () -> true));
        assertTrue(hotbar.use(first, inventory, 2, Mode.SILENT, true, () -> {
            assertFalse(hotbar.use(second, inventory, 5, Mode.NORMAL, true, () -> true));
            return inventory.getSelectedSlot() == 2;
        }));
        assertEquals(6, inventory.getSelectedSlot());
    }

    @Test
    void deferredSilentSwapRestoresTheLocalSlotEvenIfTheContinuationCheckFails() {
        inventory.setSelectedSlot(4);
        assertTrue(hotbar.use(first, inventory, 2, Mode.SILENT, false, () -> true,
                () -> inventory.getSelectedSlot() == 2));
        assertEquals(4, inventory.getSelectedSlot());

        assertThrows(IllegalStateException.class, () -> hotbar.use(second, inventory, 1, Mode.SILENT, false, () -> {
            throw new IllegalStateException();
        }, () -> true));
        assertEquals(4, inventory.getSelectedSlot());
    }

    @Test
    void silentActionsAndFailuresNeverLeaveTheTemporarySlotSelected() {
        inventory.setSelectedSlot(4);
        assertTrue(hotbar.use(first, inventory, 3, Mode.SILENT, false, () -> inventory.getSelectedSlot() == 3));
        assertEquals(4, inventory.getSelectedSlot());
        assertFalse(hotbar.use(first, inventory, 2, Mode.NORMAL, false, () -> false));
        assertEquals(4, inventory.getSelectedSlot());
        assertThrows(IllegalStateException.class, () -> hotbar.use(first, inventory, 1, Mode.SILENT, true, () -> {
            throw new IllegalStateException();
        }));
        assertEquals(4, inventory.getSelectedSlot());
        assertTrue(hotbar.use(second, inventory, Inventory.SLOT_OFFHAND, Mode.SILENT, true,
                () -> inventory.getSelectedSlot() == 4));
    }
}
