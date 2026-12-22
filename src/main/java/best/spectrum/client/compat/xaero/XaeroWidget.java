/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.xaero;

import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudText;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.ui.hud.HudWidget.Center;
import best.spectrum.client.ui.hud.HudWidget.Size;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.minimap.module.MinimapSession;
import xaero.hud.minimap.render.MinimapPipRenderState;
import xaero.hud.render.module.ModuleRenderContext;

import java.util.ArrayList;
import java.util.List;

public final class XaeroWidget implements HudWidget.Painter {
    private static boolean extracting;

    private final MapTexture texture = new MapTexture();
    private MapPreview.State previewMap;
    private final List<Label> labels = new ArrayList<>();
    private MinimapPipRenderState map;
    private boolean centered;
    private Center center;
    private boolean labelsAboveMap;
    private float units;
    private float side;
    private float left;
    private float labelHeight;

    public static boolean extracting() {
        return extracting;
    }

    private static boolean worldMapOpen() {
        final Screen screen = Minecraft.getInstance().gui.screen();
        // The world map is a separate optional mod. Include subclasses without loading any of its classes.
        for (Class<?> type = screen == null ? null : screen.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals("xaero.map.gui.GuiMap")) return true;
        }
        return false;
    }

    @Override
    public void beginFrame() {
        if (map != previewMap) {
            previewMap = null;
        }
        map = null;
        texture.clear();
        labels.clear();
        centered = false;
        center = null;
    }

    public void extract(GuiGraphicsExtractor graphics, Placement placement) {
        final Minecraft client = Minecraft.getInstance();
        if (worldMapOpen() || client.getCameraEntity() == null) return;
        final MinimapSession session = BuiltInHudModules.MINIMAP.getCurrentSession();
        if (session == null) return;

        // Fabric skips the native HUD layer under F1. Drive the same module once from Spectrum's chosen layer.
        session.prePotentialRender();
        if (!session.isActive()) return;
        final Window window = client.getWindow();
        final int scale = window.getGuiScale();
        units = scale / GuiViewport.of(window, 100).pixelScale();
        final ModuleRenderContext context = new ModuleRenderContext(graphics.guiWidth(), graphics.guiHeight(), scale);
        context.w = session.getWidth(scale);
        context.h = session.getHeight(scale);
        labelsAboveMap = placement.region() == Region.FREE ? placement.y() > .5f : placement.region().bottom;

        extracting = true;
        try {
            final Readouts readouts = new Readouts(client, graphics.guiRenderState);
            FontRenderer.withHudFont(() -> BuiltInHudModules.MINIMAP.getRenderer().render(session, context, readouts,
                    graphics.deltaTracker().getGameTimeDeltaPartialTick(true)));
        } finally {
            extracting = false;
        }
    }

    public boolean owns(MinimapPipRenderState state) {
        return map == state;
    }

    public GuiRenderState texture() {
        return texture;
    }

    @Override
    public Center screenCenter() {
        return center;
    }

    @Override
    public boolean prepare(boolean preview, boolean animate) {
        if (map != null) return true;
        if (!preview || worldMapOpen()) return false;
        final Window window = Minecraft.getInstance().getWindow();
        if (previewMap == null) {
            previewMap = new MapPreview.State(texture);
        }
        if (!previewMap.prepare(window)) return false;
        map = previewMap;
        units = 1 / GuiViewport.of(window, 100).pixelScale();
        side = map.getBoxSize() * units;
        labelsAboveMap = false;
        return true;
    }

    @Override
    public Size measure() {
        left = 0;
        float right = side;
        for (final Label label : labels) {
            left = Math.min(left, label.x - 2);
            right = Math.max(right, label.x + label.width + 2);
        }
        labelHeight = HudText.height() * 10 / 9;
        if (centered) {
            center = new Center(side / 2 - left, side / 2 + (labelsAboveMap ? labels.size() * labelHeight : 0));
        }
        return new Size(right - left, side + labelHeight * labels.size());
    }

    @Override
    public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
        final float mapX = x - left;
        final float mapY = labelsAboveMap ? y + labels.size() * labelHeight : y;
        if (map == previewMap) {
            previewMap.submit(canvas, mapX, mapY, units);
        }
        texture.draw(canvas, map, mapX, mapY, units);
        for (int i = 0; i < labels.size(); i++) {
            final Label label = labels.get(i);
            final float lineX = mapX + label.x;
            final float lineY = labelsAboveMap ? mapY - (i + 1) * labelHeight : mapY + side + i * labelHeight;
            if (label.background != 0) {
                canvas.rect(lineX - 2, lineY, label.width + 4, labelHeight, label.background);
            }
            HudText.draw(canvas, label.text, lineX, lineY, label.color, label.shadow);
        }
    }

    // Xaero still compiles and formats its own info displays, including ones added by XaeroPlus.
    public final class Readouts extends GuiGraphicsExtractor {
        private int background;
        private int lineWidth;

        private Readouts(Minecraft client, GuiRenderState state) {
            super(client, state, 0, 0);
        }

        public int begin(MinimapSession session, int x, int y) {
            final boolean enlarged = session.getProcessor().isEnlargedMap();
            map = enlarged ? session.getProcessor().getEnlargedRenderState() : session.getProcessor().getRenderState();
            // The input context is local to our tile. Xaero overrides its origin only for centered enlargement.
            centered = enlarged && (x != 0 || y != 0);
            side = map.getBoxSize() * units;
            lineWidth = Math.max(1, Math.round(side / 2));
            return lineWidth;
        }

        public int top() {
            // Xaero reverses multiline displays when the text grows upwards.
            return labelsAboveMap ? lineWidth : 0;
        }

        @Override
        public void fill(int x0, int y0, int x1, int y1, int color) {
            background = color;
        }

        @Override
        public void text(Font font, Component text, int x, int y, int color, boolean shadow) {
            // Preserve Xaero's center or edge alignment after measuring with the HUD typeface.
            final int alignment = x == 6 ? -1 : x == lineWidth - 6 - font.width(text) ? 1 : 0;
            labels.add(new Label(text, color, background, shadow, alignment));
            background = 0;
        }
    }

    private final class Label {
        private final Component text;
        private final int color;
        private final int background;
        private final boolean shadow;
        private final float width;
        private final float x;

        private Label(Component text, int color, int background, boolean shadow, int offset) {
            this.text = text;
            this.color = color;
            this.background = background;
            this.shadow = shadow;
            width = HudText.width(text);
            x = offset == 0 ? (side - width) / 2 : offset < 0 ? 12 : side - width - 12;
        }
    }
}
