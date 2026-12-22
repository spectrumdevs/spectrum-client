/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;

public final class KeepSprint extends Module {
    private enum Mode {
        VANILLA
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Server mode for KeepSprint")
            .defaultValue(Mode.VANILLA)
            .build();
    private final IntSetting slowdown = IntSetting.builder("slowdown")
            .description("Percentage of vanilla attack slowdown to keep")
            .defaultValue(0).bounds(0, 100).step(1).unit("%")
            .build();

    public KeepSprint() {
        super("KeepSprint", "Reduce slowdown after attacking a target");
        addSettings(mode, slowdown);
    }

    public double slowdownFraction() {
        return switch (mode.get()) {
            case VANILLA -> slowdown.get() / 100D;
        };
    }
}
