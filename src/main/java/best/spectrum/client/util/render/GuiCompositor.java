/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import best.spectrum.client.compat.HudIntegrations;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.gui.render.pip.GuiSkinRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class GuiCompositor implements AutoCloseable {
    private final GuiRenderState state = new GuiRenderState();
    private final GuiRenderer renderer;
    private final BackdropBlur blur = new BackdropBlur();

    public GuiCompositor(GameRenderer gameRenderer) {
        renderer = new PixelRenderer(state, gameRenderer);
    }

    public void render(Minecraft minecraft, GameRenderer gameRenderer, double scalePercent,
                       Consumer<GuiCanvas> extract) {
        Window window = minecraft.getWindow();
        TextureSetup backdrop = blur.capture(gameRenderer.mainRenderTarget(), window.getPixelDensity());
        final GuiViewport viewport = GuiViewport.of(window, scalePercent);
        final PixelGraphics graphics = new PixelGraphics(minecraft, state,
                Math.round(viewport.designX(minecraft.mouseHandler.getScaledXPos(window)) * viewport.pixelScale()),
                Math.round(viewport.designY(minecraft.mouseHandler.getScaledYPos(window)) * viewport.pixelScale()));
        extract.accept(new GuiCanvas(graphics, viewport, backdrop));
        graphics.applyCursor(window);

        GpuBufferSlice previousProjection = RenderSystem.getProjectionMatrixBuffer();
        ProjectionType previousProjectionType = RenderSystem.getProjectionType();
        try {
            renderer.render();
            renderer.endFrame();
        } finally {
            RenderSystem.setProjectionMatrix(previousProjection, previousProjectionType);
        }
    }

    public static boolean usesFramebufferCoordinates(GuiRenderer renderer) {
        return renderer instanceof PixelRenderer;
    }

    @Override
    public void close() {
        renderer.close();
        blur.close();
    }

    private static final class PixelGraphics extends GuiGraphicsExtractor {
        private PixelGraphics(Minecraft minecraft, GuiRenderState state, int mouseX, int mouseY) {
            super(minecraft, state, mouseX, mouseY);
        }

        @Override
        public int guiWidth() {
            return Minecraft.getInstance().getWindow().getWidth();
        }

        @Override
        public int guiHeight() {
            return Minecraft.getInstance().getWindow().getHeight();
        }
    }

    private static final class PixelRenderer extends GuiRenderer {
        private PixelRenderer(GuiRenderState state, GameRenderer gameRenderer) {
            super(state, gameRenderer.featureRenderDispatcher(), previews());
        }

        private static List<PictureInPictureRenderer<?>> previews() {
            final List<PictureInPictureRenderer<?>> renderers = new ArrayList<>();
            renderers.add(new GuiEntityRenderer(Minecraft.getInstance().getEntityRenderDispatcher()));
            renderers.add(new GuiSkinRenderer());
            HudIntegrations.addPreviews(renderers);
            return renderers;
        }
    }
}
