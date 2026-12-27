/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.SvgRenderer;

import java.util.List;

public final class LogoWidget implements HudWidget.Painter {
    private final SvgRenderer logo = SvgRenderer.load("/assets/spectrum/logo.svg");
    private final BooleanSetting spin = BooleanSetting.builder("spin")
            .description("Continuous rotation of the logo").build();
    private final IntSetting speed = IntSetting.builder("spin-speed")
            .description("Logo rotation speed in revolutions per minute")
            .defaultValue(30).bounds(1, 120).step(1).unit(" RPM").visibleWhen(spin::get).build();
    private long lastFrame;
    private double turns;

    @Override
    public List<Setting<?>> settings() {
        return List.of(spin, speed);
    }

    @Override
    public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
        if (!spin.get()) {
            lastFrame = 0;
            turns = 0;
            logo.draw(canvas, x, y, width, 0xffffffff);
            return;
        }

        // Accumulate elapsed turns so adjusting the speed never jumps to a new angle.
        final long now = System.nanoTime();
        if (lastFrame != 0) {
            turns = (turns + (now - lastFrame) / 60_000_000_000.0 * speed.get()) % 1;
        }
        lastFrame = now;
        logo.drawRotated(canvas, x, y, width, (float) (turns * Math.TAU), 0xffffffff);
    }
}
