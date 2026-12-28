/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.setting.IntSetting;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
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
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
    void comparesIncomingAndOutgoingEfficiencyWithoutChangingThePlayer() {
        final ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        axe.enchant(lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), 5);
        final ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        final AttributeInstance efficiency = new AttributeInstance(Attributes.MINING_EFFICIENCY, ignored -> {});
        efficiency.setBaseValue(2);
        assertEquals(28, AutoTool.toolEfficiency(efficiency, axe));
        assertEquals(2, efficiency.getValue());

        axe.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.MINING_EFFICIENCY)) {
                efficiency.addTransientModifier(modifier);
            }
        });

        assertEquals(2, AutoTool.toolEfficiency(efficiency, pickaxe));
        assertEquals(28, AutoTool.toolEfficiency(efficiency, axe));
        assertEquals(28, efficiency.getValue());
    }

    @Test
    void usesOnlyTheSelectedToolsEmulatedEfficiencyDuringMining() {
        final Holder<Enchantment> efficiency = lookup.getOrThrow(Enchantments.EFFICIENCY);
        final AutoTool.LegacyMining legacy = new AutoTool.LegacyMining(efficiency, false);
        final AttributeInstance attribute = new AttributeInstance(Attributes.MINING_EFFICIENCY, ignored -> {});
        final ItemStack pickaxe = new ItemStack(Items.NETHERITE_PICKAXE);
        pickaxe.enchant(efficiency, 5);
        assertFalse(legacy.mine(attribute, pickaxe, () -> {
            assertEquals(26, attribute.getValue());
            return false;
        }));
        assertEquals(0, attribute.getValue());

        attribute.setBaseValue(26);
        final ItemStack shovel = new ItemStack(Items.IRON_SHOVEL);
        assertThrows(IllegalStateException.class, () -> legacy.mine(attribute, shovel, () -> {
            assertEquals(0, attribute.getValue());
            throw new IllegalStateException();
        }));
        assertEquals(26, attribute.getValue());

        attribute.setBaseValue(0);
        pickaxe.forEachModifier(EquipmentSlot.MAINHAND, (type, modifier) -> {
            if (type.equals(Attributes.MINING_EFFICIENCY)) {
                attribute.addTransientModifier(modifier);
            }
        });
        assertTrue(legacy.mine(attribute, pickaxe, () -> attribute.getValue() == 26));
        assertEquals(0, attribute.getBaseValue());
    }

    @Test
    void ranksLegacyToolsUsingTheSameEfficiencyRulesAsMining() {
        final Holder<Enchantment> efficiency = lookup.getOrThrow(Enchantments.EFFICIENCY);
        final AutoTool.LegacyMining legacy = new AutoTool.LegacyMining(efficiency, false);
        final AutoTool.LegacyMining early = new AutoTool.LegacyMining(efficiency, true);
        final ItemStack pickaxe = new ItemStack(Items.DIAMOND_PICKAXE);
        pickaxe.enchant(efficiency, 5);
        inventory.setItem(0, new ItemStack(Items.IRON_SWORD));
        inventory.setItem(1, new ItemStack(Items.NETHERITE_PICKAXE));
        inventory.setItem(2, pickaxe);
        inventory.setItem(3, new ItemStack(Items.IRON_SHOVEL));

        assertEquals(2, AutoTool.bestSlot(inventory, Blocks.STONE.defaultBlockState(), legacy));
        assertEquals(3, AutoTool.bestSlot(inventory, Blocks.DIRT.defaultBlockState(), legacy));
        assertEquals(2, AutoTool.bestSlot(inventory, Blocks.DIRT.defaultBlockState(), early));
        assertEquals(3, AutoTool.bestSlot(inventory, Blocks.SNOW_BLOCK.defaultBlockState(), early));
    }

    @Test
    void selectsByBlockAndPrefersDropsOverRawSpeed() {
        inventory.setItem(0, new ItemStack(Items.GOLDEN_PICKAXE));
        inventory.setItem(3, new ItemStack(Items.IRON_PICKAXE));
        inventory.setItem(4, new ItemStack(Items.DIAMOND_AXE));
        inventory.setItem(8, new ItemStack(Items.IRON_SHOVEL));

        assertEquals(0, bestSlot(Blocks.STONE));
        assertEquals(3, bestSlot(Blocks.DIAMOND_ORE));
        assertEquals(4, bestSlot(Blocks.OAK_LOG));
        assertEquals(8, bestSlot(Blocks.DIRT));
        assertEquals(0, inventory.getSelectedSlot());
    }

    @Test
    void ranksEfficiencyOnlyWhenTheToolIsEffective() {
        final ItemStack pickaxe = new ItemStack(Items.IRON_PICKAXE);
        pickaxe.enchant(lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), 4);
        inventory.setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
        inventory.setItem(2, pickaxe);
        inventory.setItem(3, new ItemStack(Items.IRON_SHOVEL));

        assertEquals(2, bestSlot(Blocks.STONE));
        assertEquals(3, bestSlot(Blocks.DIRT));
    }

    @Test
    void usesSpecializedToolsAndLeavesBlocksWithNoSpeedBonusAlone() {
        inventory.setItem(0, new ItemStack(Items.APPLE));
        inventory.setItem(1, new ItemStack(Items.DIAMOND_HOE));
        inventory.setItem(2, new ItemStack(Items.DIAMOND_AXE));
        inventory.setItem(3, new ItemStack(Items.IRON_SWORD));
        inventory.setItem(4, new ItemStack(Items.SHEARS));

        assertEquals(1, bestSlot(Blocks.HAY_BLOCK));
        assertEquals(1, bestSlot(Blocks.SCULK));
        assertEquals(3, bestSlot(Blocks.BAMBOO));
        assertEquals(3, bestSlot(Blocks.COBWEB));
        assertEquals(4, bestSlot(Blocks.WOOL.white()));
        assertEquals(4, bestSlot(Blocks.OAK_LEAVES));
        assertEquals(4, bestSlot(Blocks.VINE));
        assertEquals(4, bestSlot(Blocks.GLOW_LICHEN));
        assertEquals(0, bestSlot(Blocks.GLASS));
    }

    @Test
    void ignoresBrokenToolsEvenWhenSelected() {
        final ItemStack broken = new ItemStack(Items.DIAMOND_PICKAXE);
        broken.setDamageValue(broken.getMaxDamage());
        inventory.setItem(0, broken);
        inventory.setItem(1, new ItemStack(Items.IRON_PICKAXE));
        inventory.setItem(2, broken.copy());
        assertEquals(1, bestSlot(Blocks.STONE));
    }

    @Test
    void keepsTheSelectedSlotOnTiesAndIgnoresToolsOutsideTheHotbar() {
        inventory.setItem(1, new ItemStack(Items.IRON_PICKAXE));
        inventory.setItem(6, new ItemStack(Items.IRON_PICKAXE));
        inventory.setSelectedSlot(6);
        inventory.setItem(9, new ItemStack(Items.DIAMOND_PICKAXE));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.DIAMOND_SHOVEL));

        assertEquals(6, bestSlot(Blocks.STONE));
        assertEquals(6, bestSlot(Blocks.DIRT));
    }

    private int bestSlot(Block block) {
        return AutoTool.bestSlot(inventory, block.defaultBlockState(), null);
    }
}
