/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.setting.EnumSetting;
import net.minecraft.client.player.ClientInput;
import net.minecraft.world.entity.player.Input;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class SafewalkTest {
    @Test
    void onlyEagleAddsSneakAndPreservesTheOtherKeys() {
        final Safewalk safewalk = new Safewalk();
        final ClientInput controls = new ClientInput();
        final Input bridging = new Input(false, true, true, false, false, false, true);
        controls.keyPresses = bridging;

        safewalk.onEdge(controls);
        assertSame(bridging, controls.keyPresses);

        final EnumSetting<?> mode = (EnumSetting<?>) safewalk.groups().stream()
                .flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals("mode")).findFirst().orElseThrow();
        selectEagle(mode);
        safewalk.onEdge(controls);
        assertEquals(new Input(false, true, true, false, false, true, true), controls.keyPresses);
    }

    private static <E extends Enum<E>> void selectEagle(EnumSetting<E> mode) {
        mode.set(Enum.valueOf(mode.get().getDeclaringClass(), "EAGLE"));
    }
}
