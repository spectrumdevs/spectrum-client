/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.setting.IntSetting;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutoToolTest {
    private static HolderLookup.Provider lookup;
    private final Inventory inventory = new Inventory(null, new EntityEquipment());

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try (final MultiPackResourceManager resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource().fullResources()))) {
            TagLoader.loadTagsForExistingRegistries(resources,
                    RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY))
                    .forEach(Registry.PendingTags::apply);
        }
        lookup = VanillaRegistries.createWorldLookup();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void waitsOnlyAfterSwitchingToolsAndCountsTicksRatherThanMiningCalls() {
        final AutoTool tool = new AutoTool();
        final IntSetting delay = (IntSetting) tool.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals("tick-delay")).findFirst().orElseThrow();

        assertEquals(0, delay.get());
        assertTrue(tool.ready(0, 3, 10));

        delay.set(2);
        assertTrue(tool.ready(0, 3, 11));
        assertFalse(tool.ready(0, 4, 12));
        assertFalse(tool.ready(0, 4, 12));
        assertFalse(tool.ready(0, 4, 13));
        assertTrue(tool.ready(0, 4, 14));
        assertTrue(tool.ready(0, 4, 15));

        assertFalse(tool.ready(0, 5, 16));
        assertFalse(tool.ready(5, 5, 17));
        assertTrue(tool.ready(5, 5, 18));
        assertTrue(tool.ready(6, 6, 19));
    }

    @Test
    void waitsForThePreviousToolsEfficiencyToClear() {
        final ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        axe.enchant(lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), 5);
        final ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        final AttributeInstance efficiency = new AttributeInstance(Attributes.MINING_EFFICIENCY, ignored -> {});
        axe.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.MINING_EFFICIENCY)) {
                efficiency.addTransientModifier(modifier);
            }
        });

        assertTrue(AutoTool.hasStaleEfficiency(efficiency, pickaxe, Blocks.STONE.defaultBlockState()));
        assertFalse(AutoTool.hasStaleEfficiency(efficiency, pickaxe, Blocks.DIRT.defaultBlockState()));
        assertFalse(AutoTool.hasStaleEfficiency(efficiency, axe, Blocks.OAK_LOG.defaultBlockState()));
        efficiency.removeModifiers();
        assertFalse(AutoTool.hasStaleEfficiency(efficiency, pickaxe, Blocks.STONE.defaultBlockState()));
    }

    @Test
    void selectsByBlockAndPrefersDropsOverRawSpeed() {
        inventory.setItem(0, new ItemStack(Items.GOLDEN_PICKAXE));
        inventory.setItem(3, new ItemStack(Items.IRON_PICKAXE));
        inventory.setItem(4, new ItemStack(Items.DIAMOND_AXE));
        inventory.setItem(8, new ItemStack(Items.IRON_SHOVEL));

        assertEquals(0, AutoTool.bestSlot(inventory, Blocks.STONE.defaultBlockState()));
        assertEquals(3, AutoTool.bestSlot(inventory, Blocks.DIAMOND_ORE.defaultBlockState()));
        assertEquals(4, AutoTool.bestSlot(inventory, Blocks.OAK_LOG.defaultBlockState()));
        assertEquals(8, AutoTool.bestSlot(inventory, Blocks.DIRT.defaultBlockState()));
        assertEquals(0, inventory.getSelectedSlot());
    }

    @Test
    void ranksEfficiencyOnlyWhenTheToolIsEffective() {
        final ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        pickaxe.enchant(lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), 4);
        inventory.setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
        inventory.setItem(2, pickaxe);
        inventory.setItem(3, new ItemStack(Items.IRON_SHOVEL));

        assertEquals(2, AutoTool.bestSlot(inventory, Blocks.STONE.defaultBlockState()));
        assertEquals(3, AutoTool.bestSlot(inventory, Blocks.DIRT.defaultBlockState()));
    }

    @Test
    void keepsTheSelectedSlotOnTiesAndIgnoresToolsOutsideTheHotbar() {
        inventory.setItem(1, new ItemStack(Items.IRON_PICKAXE));
        inventory.setItem(6, new ItemStack(Items.IRON_PICKAXE));
        inventory.setSelectedSlot(6);
        inventory.setItem(9, new ItemStack(Items.DIAMOND_PICKAXE));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.DIAMOND_SHOVEL));

        assertEquals(6, AutoTool.bestSlot(inventory, Blocks.STONE.defaultBlockState()));
        assertEquals(6, AutoTool.bestSlot(inventory, Blocks.DIRT.defaultBlockState()));
    }
}
