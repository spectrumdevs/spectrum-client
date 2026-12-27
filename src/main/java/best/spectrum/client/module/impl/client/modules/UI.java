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
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.SystemFonts;

public final class UI extends Module {
    private final BooleanSetting everywhere = BooleanSetting.builder("custom-font-everywhere")
            .defaultValue(true)
            .description("Spectrum font for Minecraft text")
            .build();
    private final TextSetting family = TextSetting.builder("family")
            .defaultValue(SystemFonts.BUNDLED)
            .choices(SystemFonts::families, "Search fonts")
            .description("Font family for Spectrum text")
            .build();
    private final DoubleSetting fontScale = DoubleSetting.builder("font-scale")
            .displayName("Scale")
            .defaultValue(100D).bounds(75D, 135D).step(1D).unit("%")
            .description("Size of Spectrum text")
            .build();
    private final DoubleSetting offsetX = offset("offset-x", "Horizontal offset of Minecraft text");
    private final DoubleSetting offsetY = offset("offset-y", "Vertical offset of Minecraft text");

    public UI() {
        super("UI", "Customize fonts in Spectrum and Minecraft", Capability.ALWAYS_ON);
        addGroup(SettingGroup.builder("font")
                .add(everywhere).add(family).add(fontScale).add(offsetX).add(offsetY).build());
    }

    private DoubleSetting offset(String key, String description) {
        return DoubleSetting.builder(key)
                .defaultValue(0D).bounds(-2D, 2D).step(0.1D)
                .visibleWhen(everywhere::get)
                .description(description)
                .build();
    }

    @Subscribe
    private void onFrameStart(FrameStartEvent event) {
        FontRenderer.beginFrame(event.client(), family.get(), everywhere.get(), fontScale.get().floatValue() / 100,
                offsetX.get().floatValue(), offsetY.get().floatValue());
    }
}
