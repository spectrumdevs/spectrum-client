/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat;

import best.spectrum.client.compat.minihud.MiniHudWidget;
import best.spectrum.client.compat.xaero.MapPreview;
import best.spectrum.client.compat.xaero.XaeroWidget;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.FrameStartEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HudIntegrations {
    private static final Map<String, HudWidget> WIDGETS = new LinkedHashMap<>();

    private HudIntegrations() {
    }

    public static void register(List<HudWidget> widgets) {
        if (supported("minihud", "fi.dy.masa.minihud.event.RenderHandler")) {
            WIDGETS.put("minihud", HudWidget.builder("minihud", "MiniHUD")
                    .disabledByDefault().draw(new MiniHudWidget()));
        }
        if (supported("xaerominimap", "xaero.hud.render.HudRenderer", "xaero.hud.minimap.module.MinimapSession",
                "xaero.hud.minimap.module.MinimapRenderer", "xaero.hud.minimap.render.MinimapPipRenderer",
                "xaero.common.minimap.render.MinimapRenderer", "xaero.common.minimap.render.MinimapRendererHelper")) {
            WIDGETS.put("xaero", HudWidget.builder("xaero", "Xaero")
                    .at(Region.TOP_RIGHT).disabledByDefault().draw(new XaeroWidget()));
        }
        if (!WIDGETS.isEmpty()) {
            widgets.addAll(WIDGETS.values());
            EventManager.getInstance().register(new HudIntegrations());
        }
    }

    public static void addPreviews(List<PictureInPictureRenderer<?>> renderers) {
        if (WIDGETS.containsKey("xaero")) {
            renderers.add(new MapPreview());
        }
    }

    private static boolean supported(String mod, String... targets) {
        if (!FabricLoader.getInstance().isModLoaded(mod)) return false;
        try {
            for (final String target : targets) {
                if (!HudHook.class.isAssignableFrom(Class.forName(target, false, HudHook.class.getClassLoader()))) {
                    return false;
                }
            }
            return true;
        } catch (ClassNotFoundException | LinkageError incompatible) {
            return false;
        }
    }

    // Ownership survives the HUD module being switched off. Only releasing the widget restores native drawing.
    public static boolean adopted(String id) {
        final HudWidget widget = WIDGETS.get(id);
        return widget != null && widget.placement().visible();
    }

    public static HudWidget.Painter content(String id) {
        return WIDGETS.get(id).content();
    }

    @Subscribe
    private void beginFrame(FrameStartEvent event) {
        for (final HudWidget widget : WIDGETS.values()) {
            widget.content().beginFrame();
        }
    }

    public static void extract(GuiGraphicsExtractor graphics) {
        final HudWidget xaero = WIDGETS.get("xaero");
        if (xaero != null && xaero.placement().visible()) {
            ((XaeroWidget) xaero.content()).extract(graphics, xaero.placement());
        }
    }
}
