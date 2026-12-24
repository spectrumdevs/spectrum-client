/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import net.minecraft.world.entity.player.Input;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeepSprintTest {
    private final KeepSprint keepSprint = new KeepSprint();
    private final EnumSetting<?> mode = (EnumSetting<?>) setting("mode");

    @Test
    void extraSwingRequiresSwingModeAndForwardSprint() {
        final Input forward = new Input(true, false, false, false, false, false, false);
        assertFalse(keepSprint.shouldSwingBeforeAttack(true, forward));

        selectSwing(mode);
        assertTrue(keepSprint.shouldSwingBeforeAttack(true, forward));
        assertFalse(keepSprint.shouldSwingBeforeAttack(false, forward));
        assertFalse(keepSprint.shouldSwingBeforeAttack(true, Input.EMPTY));
        assertFalse(keepSprint.shouldSwingBeforeAttack(true, new Input(true, true, false, false, false, false, true)));
    }

    @Test
    void swingIgnoresButPreservesVanillaSlowdown() {
        final IntSetting slowdown = (IntSetting) setting("slowdown");
        slowdown.set(75);
        selectSwing(mode);
        assertFalse(slowdown.isVisible());
        assertEquals(0D, keepSprint.slowdownFraction());

        mode.reset();
        assertTrue(slowdown.isVisible());
        assertEquals(0.75D, keepSprint.slowdownFraction());
    }

    private Setting<?> setting(String id) {
        return keepSprint.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    private static <E extends Enum<E>> void selectSwing(EnumSetting<E> mode) {
        mode.set(Enum.valueOf(mode.get().getDeclaringClass(), "SWING"));
    }
}
