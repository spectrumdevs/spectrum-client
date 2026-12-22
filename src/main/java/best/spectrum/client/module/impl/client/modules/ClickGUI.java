/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.client.modules;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.SettingGroup;

public final class ClickGUI extends Module {
    private final DoubleSetting scale = DoubleSetting.builder("scale")
            .defaultValue(100D).bounds(70D, 140D).step(1D).unit("%")
            .description("Resize the category board.")
            .build();
    private final BooleanSetting animations = BooleanSetting.builder("animations")
            .defaultValue(true)
            .description("Animate changes to rows and inline settings.")
            .build();
    private final BooleanSetting openAnywhere = BooleanSetting.builder("open-anywhere")
            .defaultValue(true)
            .description("Allow the ClickGUI to open over other Minecraft screens.")
            .build();

    public ClickGUI() {
        super("ClickGUI", "Switch panels with Shift+Tab or Ctrl+Tab. Move focus forward with Tab or back with Ctrl+Shift+Tab.",
                Capability.SETTINGS_ONLY);
        addGroup(SettingGroup.builder("appearance").add(scale).add(animations).build());
        addGroup(SettingGroup.builder("behavior").add(openAnywhere).build());
    }

    public double scalePercent() {
        return scale.get();
    }

    public boolean animationsEnabled() {
        return animations.get();
    }

    public boolean openAnywhere() {
        return openAnywhere.get();
    }
}
