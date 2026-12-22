/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.xaero;

import best.spectrum.client.mixin.xaero.MinimapOverlayInvoker;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.Renderer2d;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix4fStack;
import xaero.common.HudMod;
import xaero.common.minimap.render.MinimapRendererHelper;
import xaero.hud.gui.util.GuiUtils;
import xaero.hud.minimap.common.config.MinimapConfigConstants;
import xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions;
import xaero.hud.minimap.config.util.MinimapConfigClientUtils;
import xaero.hud.minimap.render.MinimapPipRenderState;
import xaero.hud.minimap.render.MinimapPipRenderer;
import xaero.hud.render.TextureLocations;
import xaero.lib.XaeroLib;
import xaero.lib.client.config.ClientConfigManager;
import xaero.lib.client.graphics.util.TextureUtils;
import xaero.lib.client.gui.util.graphics.GuiGraphicsUtils;

/** Uses Xaero's picture-in-picture renderer without starting a world session or reading any chunks. */
public final class MapPreview extends MinimapPipRenderer<MapPreview.State> {
    private static final int INSET = 9;
    private State rendered;

    public MapPreview() {
        super(State.class);
    }

    static final class State extends MinimapPipRenderState {
        private final MapTexture destination;
        private int fontRevision;
        private boolean round;

        State(MapTexture destination) {
            this.destination = destination;
        }

        boolean prepare(Window window) {
            final HudMod mod = HudMod.INSTANCE;
            if (mod == null || mod.getMinimap() == null) return false;

            final ClientConfigManager config = mod.getHudConfigs().getClientConfigManager();
            final float scale = GuiUtils.getMinimapScale(config);
            final int size = MinimapConfigClientUtils.getEffectiveMinimapSize() + 2 * INSET;
            final int guiScale = window.getGuiScale();
            // The editor compositor uses framebuffer pixels. Match the live map's rounding to whole GUI units.
            final int pixels = (int) (size * scale / guiScale) * guiScale;
            if (getSize() == size && getBoxSize() == pixels && getMinimapScale() == scale
                    && fontRevision == FontRenderer.revision()) return true;

            round = config.getEffective(MinimapProfiledConfigOptions.SHAPE) == 1;
            fontRevision = FontRenderer.revision();
            update(0, 0, window.getWidth(), window.getHeight(), 1, scale, size, pixels, 0,
                    XaeroLib.INSTANCE.getClient().getBufferProvider());
            return true;
        }

        void submit(GuiCanvas canvas, float x, float y, float units) {
            final float inset = INSET * getMinimapScale() * units;
            final float side = (getSize() - 2 * INSET) * getMinimapScale() * units;
            canvas.roundedRect(x + inset, y + inset, side, side, round ? side / 2 : 0,
                    Renderer2d.ALL_CORNERS, 0xff000000);
            canvas.graphics().guiRenderState.addPicturesInPictureState(this);
        }
    }

    @Override
    public void prepare(State state, GuiRenderState target, FeatureRenderDispatcher dispatcher, int guiScale) {
        // The preview has no moving parts. Dragging, tiling and scaling only transform the existing blit.
        if (rendered == state && state.prepared) {
            blitTexture(state, state.destination);
            return;
        }
        rendered = null;
        state.prepared = false;
        super.prepare(state, target, dispatcher, guiScale);
    }

    @Override
    protected void renderToTexture(State state, PoseStack unused, SubmitNodeCollector collector) {
        final HudMod mod = HudMod.INSTANCE;
        final ClientConfigManager config = mod.getHudConfigs().getClientConfigManager();
        final MinimapOverlayInvoker renderer = (MinimapOverlayInvoker) mod.getMinimap().getMinimapFBORenderer();
        final float scale = state.getMinimapScale();
        final int radius = (int) ((state.getSize() - 2 * INSET) * scale / 2);
        final int outer = radius + (int) (3 * scale);
        final Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix().identity();
        try {
            final PoseStack pose = new PoseStack();
            pose.translate(state.getScaledHorizontalPadding() + INSET * scale,
                    state.getScaledVerticalPadding() + INSET * scale, 0);
            pose.pushPose();
            pose.scale(scale, scale, 1);
            MapFrame.draw(pose, mod.getMinimap().getMinimapFBORenderer().getHelper(), config,
                    state.getSize() - 2 * INSET, state.round);
            pose.popPose();
            // Xaero places compass backgrounds just in front of the frame's transparent texels.
            pose.translate(radius, radius, .5f);
            // Use a fixed north-facing view. No camera, world, player or team is needed.
            renderer.spectrum$compass(pose, mod.getSettings(), config, state.getCvc(), outer, outer, radius,
                    1, 0, state.round, scale);
            state.getCvc().endBatch();
            pose.scale(scale / 2, scale / 2, 1);
            drawMarker(pose, renderer, config, state);
            rendered = state;
        } finally {
            view.popMatrix();
        }
    }

    private static void drawMarker(PoseStack pose, MinimapOverlayInvoker renderer, ClientConfigManager config,
                                   State state) {
        final int marker = config.getEffective(MinimapProfiledConfigOptions.RADAR_MAIN_ENTITY);
        final boolean locked = MinimapConfigClientUtils.getEffectiveNorthLocked(state.getSize() - 2 * INSET,
                state.round ? 1 : 0);
        if (!locked && marker == 0) {
            // Xaero's crosshair inverts the underlying map. On blank black terrain the result is white.
            final MinimapRendererHelper helper = HudMod.INSTANCE.getMinimap().getMinimapFBORenderer().getHelper();
            helper.drawMyColoredRect(pose, -5, -1, 5, 1, false);
            helper.drawMyColoredRect(pose, -1, -5, 1, 5, false);
            return;
        }

        final PreparedRenderType.Texture icons = new PreparedRenderType.Texture("Sampler0",
                TextureUtils.getView(TextureLocations.GUI_TEXTURES),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        if (!locked && marker == 1) {
            drawDot(pose, icons, config);
            return;
        }

        final int index = config.getEffective(MinimapProfiledConfigOptions.ARROW_COLOR);
        final float[] color = MinimapConfigConstants.ARROW_COLORS[Math.max(0, index)];
        final float alpha = config.getEffective(MinimapProfiledConfigOptions.ARROW_OPACITY) / 100f;
        renderer.spectrum$arrow(pose, 180, 0, -2, 0, 0, 0, alpha * alpha * .3f, icons, config);
        renderer.spectrum$arrow(pose, 180, 0, 2, 0, 0, 0, alpha * alpha * .5f, icons, config);
        renderer.spectrum$arrow(pose, 180, 0, 0, color[0], color[1], color[2], color[3] * alpha, icons, config);
    }

    private static void drawDot(PoseStack pose, PreparedRenderType.Texture icons, ClientConfigManager config) {
        // Xaero packs the radar dots vertically in its GUI atlas.
        if (config.getEffective(MinimapProfiledConfigOptions.RADAR_DOTS_STYLE) == 1) {
            GuiGraphicsUtils.blit(icons, pose, -4, -4, 9, 77, 8, 8, false);
            return;
        }
        switch (config.getEffective(MinimapProfiledConfigOptions.RADAR_MAIN_DOT_SIZE)) {
            case 1 -> drawDot(pose, icons, 9, 108);
            case 3 -> drawDot(pose, icons, 15, 128);
            case 4 -> drawDot(pose, icons, 21, 160);
            default -> drawDot(pose, icons, 11, 117);
        }
    }

    private static void drawDot(PoseStack pose, PreparedRenderType.Texture icons, int diameter, int v) {
        pose.translate(-diameter / 2f, -diameter / 2f, 0);
        GuiGraphicsUtils.blit(icons, pose, 0, 0, 0, v, diameter, diameter, false);
    }
}
