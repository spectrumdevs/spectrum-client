/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.TestModules;
import best.spectrum.client.module.impl.player.PlayerRegistry;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FastPlaceTest {
    private final ModuleManager manager = TestModules.create(new PlayerRegistry());
    private final FastPlace fastPlace = manager.find(FastPlace.class).orElseThrow();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @AfterEach
    void unregister() {
        manager.modules().forEach(EventManager.getInstance()::unregister);
    }

    @Test
    void defaultAllowsOneUsePerTick() {
        assertTrue(fastPlace.tryUse(0));
        assertFalse(fastPlace.tryUse(0));
        assertTrue(fastPlace.tryUse(1));
        assertTrue(fastPlace.tryUse(2));
    }

    @Test
    void extraClicksDoNotExtendTheGap() {
        final IntSetting delay = (IntSetting) setting("tick-delay");
        for (int gap = 1; gap <= 20; gap++) {
            delay.set(gap);
            final long start = 100L * gap;
            assertTrue(fastPlace.tryUse(start));
            for (long tick = start; tick <= start + gap; tick++) {
                assertFalse(fastPlace.ready(tick));
                assertFalse(fastPlace.tryUse(tick));
            }
            assertTrue(fastPlace.tryUse(start + gap + 1));
        }
    }

    @Test
    void eitherHandQualifiesAndBlocksOnlyCanBeDisabled() {
        final ItemStack block = new ItemStack(Items.STONE);
        final ItemStack bottle = new ItemStack(Items.EXPERIENCE_BOTTLE);
        assertTrue(fastPlace.appliesTo(block, ItemStack.EMPTY));
        assertTrue(fastPlace.appliesTo(bottle, block));
        assertFalse(fastPlace.appliesTo(bottle, ItemStack.EMPTY));

        ((BooleanSetting) setting("blocks-only")).set(false);
        assertTrue(fastPlace.appliesTo(bottle, ItemStack.EMPTY));
        assertTrue(fastPlace.appliesTo(ItemStack.EMPTY, ItemStack.EMPTY));
    }

    @Test
    void changingWorldsOrDisablingClearsTheDelay() {
        assertFalse(fastPlace.isEnabled());
        manager.setEnabled(fastPlace, true);
        assertTrue(fastPlace.tryUse(10));
        EventManager.getInstance().post(new WorldChangeEvent(null, null));
        assertTrue(fastPlace.tryUse(10));
        manager.setEnabled(fastPlace, false);
        manager.setEnabled(fastPlace, true);
        assertTrue(fastPlace.tryUse(10));
    }

    private Setting<?> setting(String id) {
        return fastPlace.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }
}
