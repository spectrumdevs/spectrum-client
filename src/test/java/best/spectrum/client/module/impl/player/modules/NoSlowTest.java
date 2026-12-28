/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.Setting;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoSlowTest {
    private final NoSlow noSlow = new NoSlow();
    private final EnumSetting<?> mode = (EnumSetting<?>) setting("mode");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(DataComponentInitializers.PendingComponents::apply);
    }

    @Test
    void vanillaRemovesSlowdownEveryTick() {
        assertTrue(noSlow.removesSlowdown(0, false));
        assertTrue(noSlow.removesSlowdown(1, false));
        assertTrue(noSlow.removesSlowdown(2, true));
        assertTrue(noSlow.removesSlowdown(3, false));
    }

    @Test
    void grimAlternatesAndRepeatedQueriesDoNotAdvanceThePhase() {
        selectGrim(mode);
        assertTrue(noSlow.removesSlowdown(0, false));
        assertTrue(noSlow.removesSlowdown(0, false));
        assertFalse(noSlow.removesSlowdown(1, false));
        assertFalse(noSlow.removesSlowdown(1, false));
        assertTrue(noSlow.removesSlowdown(2, false));
        assertFalse(noSlow.removesSlowdown(3, false));
        assertFalse(noSlow.removesSlowdown(7, false));
        assertTrue(noSlow.removesSlowdown(8, false));
    }

    @Test
    void jumpsRestartTheSequenceRegardlessOfTickParity() {
        selectGrim(mode);
        assertTrue(noSlow.removesSlowdown(11, true));
        assertTrue(noSlow.removesSlowdown(11, false));
        assertFalse(noSlow.removesSlowdown(12, false));
        assertTrue(noSlow.removesSlowdown(13, false));
        assertFalse(noSlow.removesSlowdown(14, false));

        assertTrue(noSlow.removesSlowdown(24, true));
        assertFalse(noSlow.removesSlowdown(25, false));
        assertTrue(noSlow.removesSlowdown(26, false));
        assertFalse(noSlow.removesSlowdown(27, false));
    }

    @Test
    void selectedActionsAndSprintApplyOnSlowedTicksToo() {
        selectGrim(mode);
        final ItemStack bow = new ItemStack(Items.BOW);
        assertFalse(noSlow.removesSlowdown(1, false));
        assertTrue(noSlow.appliesTo(bow));
        assertTrue(noSlow.appliesTo(new ItemStack(Items.SHIELD)));
        assertTrue(noSlow.appliesTo(new ItemStack(Items.GOLDEN_APPLE)));
        assertTrue(noSlow.allowsSprinting());

        ((BooleanSetting) setting("sprint")).set(false);
        assertFalse(noSlow.allowsSprinting());
        ((EnumMultiSelectSetting<?>) setting("actions")).set(Set.of());
        assertFalse(noSlow.appliesTo(bow));
    }

    private Setting<?> setting(String id) {
        return noSlow.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    private static <E extends Enum<E>> void selectGrim(EnumSetting<E> mode) {
        mode.set(Enum.valueOf(mode.get().getDeclaringClass(), "GRIM"));
    }
}
