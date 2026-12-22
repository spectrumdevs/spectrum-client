/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat;

import best.spectrum.client.compat.minihud.MiniHudWidget;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.FrameStartEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.ui.hud.HudWidget;
import net.fabricmc.loader.api.FabricLoader;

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
        if (!WIDGETS.isEmpty()) {
            widgets.addAll(WIDGETS.values());
            EventManager.getInstance().register(new HudIntegrations());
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
}
