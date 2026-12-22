/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.client.modules;

import best.spectrum.client.event.FrameStartEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.SystemFonts;

public final class UI extends Module {
    private final TextSetting family = TextSetting.builder("family")
            .defaultValue(SystemFonts.BUNDLED)
            .choices(SystemFonts::families, "Search fonts")
            .description("Choose an installed font or the bundled IBM Plex Mono.")
            .build();
    private final DoubleSetting fontScale = DoubleSetting.builder("font-scale")
            .defaultValue(100D).bounds(75D, 135D).step(1D).unit("%")
            .description("Scale the text in the client interface.")
            .build();

    public UI() {
        super("UI", "Configure the client interface.", Capability.ALWAYS_ON);
        addGroup(SettingGroup.builder("font")
                .add(family).add(fontScale).build());
    }

    @Subscribe
    private void onFrameStart(FrameStartEvent event) {
        FontRenderer.beginFrame(family.get(), fontScale.get().floatValue() / 100);
    }
}
