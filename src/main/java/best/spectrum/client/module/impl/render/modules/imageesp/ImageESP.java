/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules.imageesp;

import best.spectrum.client.event.InGameOverlayRenderEvent;
import best.spectrum.client.event.RendererShutdownEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.ChatFormatter;
import best.spectrum.client.util.render.image.ImageRenderer;
import best.spectrum.client.util.render.image.ImageSource;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

public final class ImageESP extends Module {
    private final TextSetting source = TextSetting.builder("image-source")
            .description("Direct public HTTP(S) URL or PNG, JPEG, or GIF in config/spectrum/images")
            .validator(value -> value.length() <= ImageSource.MAX_SOURCE_LENGTH)
            .defaultValue("https://git.spectrum.best/spectrum-assets/spectrum.png")
            .build();
    private final BooleanSetting stretch = BooleanSetting.builder("stretch")
            .description("Stretch to the player's bounds. Turn off to preserve the image's proportions.")
            .defaultValue(true)
            .build();

    private ImageRenderer renderer;

    public ImageESP() {
        super("ImageESP", "Overlays an image on other players");
        addGroup(SettingGroup.builder("general")
                .add(source)
                .add(stretch)
                .build());
    }

    @Override
    protected void onEnable() {
        renderer = new ImageRenderer();
    }

    @Override
    protected void onDisable() {
        closeRenderer();
    }

    @Subscribe
    private void onRendererShutdown(RendererShutdownEvent event) {
        closeRenderer();
    }

    @Subscribe
    private void onOverlayRender(InGameOverlayRenderEvent event) {
        final Minecraft client = Minecraft.getInstance();
        if (renderer == null || client.level == null || client.player == null) return;

        final boolean isReady = renderer.update(source.get());
        final String failure = renderer.takeFailure();
        if (failure != null) {
            ChatFormatter.error("ImageESP could not load the image. " + failure);
        }
        if (!isReady) return;

        final Camera camera = client.gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;

        final GuiGraphicsExtractor graphics = event.graphics();
        final Matrix4f projection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        final float partialTick = event.deltaTracker().getGameTimeDeltaPartialTick(false);
        final boolean shouldStretch = stretch.get();
        for (AbstractClientPlayer player : client.level.players()) {
            if (player == client.player || player.isRemoved() || !player.isAlive()) continue;

            final AABB box = player.getBoundingBox().move(player.getPosition(partialTick).subtract(player.position()));
            final ScreenRectangle bounds = PlayerProjection.project(box, projection, camera.position(),
                    graphics.guiWidth(), graphics.guiHeight());
            if (bounds == null) continue;

            final ScreenRectangle imageBounds = shouldStretch ? bounds : fit(bounds, renderer.width(), renderer.height());
            renderer.draw(graphics, imageBounds);
        }
    }

    private void closeRenderer() {
        if (renderer == null) return;

        renderer.close();
        renderer = null;
    }

    private static ScreenRectangle fit(ScreenRectangle bounds, int width, int height) {
        final float scale = Math.min((float) bounds.width() / width, (float) bounds.height() / height);
        final int scaledWidth = Math.max(1, Math.round(width * scale));
        final int scaledHeight = Math.max(1, Math.round(height * scale));
        return new ScreenRectangle(bounds.left() + (bounds.width() - scaledWidth) / 2,
                bounds.top() + (bounds.height() - scaledHeight) / 2, scaledWidth, scaledHeight);
    }
}
