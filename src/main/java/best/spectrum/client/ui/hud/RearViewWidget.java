/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.hud.HudWidget.Size;
import best.spectrum.client.util.color.Rgba;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.RearViewRenderer;
import best.spectrum.client.util.render.Renderer2d;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;

import java.util.List;

public final class RearViewWidget implements HudWidget.Painter {
    private static final float WIDTH = 384;
    private final BooleanSetting matchWindow = BooleanSetting.builder("match-window")
            .defaultValue(true).description("Same aspect ratio as the Minecraft window").build();
    private final DoubleSetting aspectRatio = DoubleSetting.builder("aspect-ratio")
            .description("Width of the rear view relative to its height")
            .defaultValue(2D).bounds(0.5D, 5D).step(0.01D).unit(":1")
            .visibleWhen(() -> !matchWindow.get()).build();
    private final BooleanSetting mirror = BooleanSetting.builder("mirror")
            .defaultValue(true).description("Horizontally mirrored rear view").build();
    private final BooleanSetting lockPitch = BooleanSetting.builder("lock-pitch")
            .description("Level rear view while looking up or down").build();
    private final BooleanSetting border = BooleanSetting.builder("border")
            .description("Border around the rear view").defaultValue(true).build();
    private final IntSetting borderWidth = IntSetting.builder("border-width")
            .description("Thickness of the widget border")
            .defaultValue(3).bounds(1, 16).step(1).visibleWhen(border::get).build();
    private final ColorSetting borderColor = ColorSetting.builder("border-color")
            .description("Color of the widget border")
            .defaultValue(Rgba.fromArgb(0xff0a1e36)).visibleWhen(border::get).build();
    private final BooleanSetting rounded = BooleanSetting.builder("rounded")
            .displayName("Rounded Corners")
            .description("Rounded corners on the rear view").defaultValue(true).build();
    private final IntSetting radius = IntSetting.builder("radius")
            .displayName("Corner Radius")
            .description("Radius of the rounded corners")
            .defaultValue(14).bounds(1, 96).step(1).visibleWhen(rounded::get).build();
    private final HudWidget widget = HudWidget.builder("rear-view", "RearView")
            .at(HudLayout.Region.TOP_CENTER).disabledByDefault().withoutBackdrop().draw(this);

    public HudWidget widget() {
        return widget;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(matchWindow, aspectRatio, mirror, lockPitch, border, borderWidth, borderColor, rounded, radius);
    }

    public void request(GuiViewport viewport) {
        final Size image = imageSize(viewport.width(), viewport.height());
        final float scale = viewport.pixelScale() * widget.scaleFactor();
        RearViewRenderer.INSTANCE.request(image.width() * scale, image.height() * scale, lockPitch.get());
    }

    Size imageSize(float windowWidth, float windowHeight) {
        final float ratio = matchWindow.get() ? windowWidth / windowHeight : aspectRatio.get().floatValue();
        return new Size(WIDTH * Math.min(1, ratio), WIDTH / Math.max(1, ratio));
    }

    private float inset() {
        return border.get() ? borderWidth.get() : 0;
    }

    @Override
    public Size measure() {
        final Window window = Minecraft.getInstance().getWindow();
        final Size image = imageSize(Math.max(1, window.getWidth()), Math.max(1, window.getHeight()));
        return new Size(image.width() + 2 * inset(), image.height() + 2 * inset());
    }

    @Override
    public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
        final float inset = inset();
        final float outer = rounded.get() ? Math.min(radius.get(), Math.min(width, height) / 2) : 0;
        final float inner = Math.max(0, outer - inset);
        if (inset > 0) {
            canvas.roundedRect(x, y, width, height, outer, Renderer2d.ALL_CORNERS, borderColor.get().argb());
        }

        final TextureSetup texture = RearViewRenderer.INSTANCE.texture();
        if (texture != null) {
            canvas.roundedTexture(x + inset, y + inset, width - 2 * inset, height - 2 * inset, inner, texture, mirror.get());
        } else {
            // The editor also opens from the title screen, where there is no world to capture.
            canvas.roundedRect(x + inset, y + inset, width - 2 * inset, height - 2 * inset, inner,
                    Renderer2d.ALL_CORNERS, 0xff142e49);
            HudText.draw(canvas, widget.name(), x + (width - HudText.width(widget.name())) / 2,
                    y + (height - HudText.height()) / 2, HudText.LABEL, false);
        }
    }
}
