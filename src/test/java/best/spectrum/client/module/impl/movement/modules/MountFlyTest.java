/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.Setting;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MountFlyTest {
    @Test
    void doubleSteerAcceleratesToTheSelectedLimitAndRestartsAfterStopping() {
        final MountFly mountFly = new MountFly();
        final List<Setting<?>> speeds = mountFly.groups().stream()
                .flatMap(group -> group.settings().stream())
                .filter(setting -> setting.isVisible() && setting.id().endsWith("-speed")).toList();
        assertEquals(1, speeds.size());
        assertEquals("max-speed", speeds.getFirst().id());
        final DoubleSetting maxSpeed = (DoubleSetting) speeds.getFirst();
        assertEquals(1D, maxSpeed.get());

        for (int tick = 0; tick <= 30; tick++) {
            assertEquals(0.4D + tick * 0.02D, mountFly.tickSpeed(true), 1E-9);
        }
        assertEquals(1D, mountFly.tickSpeed(true));

        maxSpeed.set(0.43D);
        assertEquals(0.43D, mountFly.tickSpeed(true));
        assertEquals(0D, mountFly.tickSpeed(false));
        assertEquals(0.4D, mountFly.tickSpeed(true));
        assertEquals(0.42D, mountFly.tickSpeed(true), 1E-9);
        assertEquals(0.43D, mountFly.tickSpeed(true));
    }
}
