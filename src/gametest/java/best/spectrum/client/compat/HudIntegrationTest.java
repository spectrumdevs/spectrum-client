/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat;

import best.spectrum.client.mixin.sodium.ViewportAccessor;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.util.render.RearViewRenderer;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import java.util.List;

public final class HudIntegrationTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        final boolean enabled = Boolean.getBoolean("spectrum.testHudMods");
        for (final String mod : List.of("minihud", "xaerominimap", "sodium")) {
            if (FabricLoader.getInstance().isModLoaded(mod) != enabled) {
                throw new AssertionError("Unexpected HUD mod configuration for " + mod);
            }
        }
        if (!enabled) return;
        if (!ViewportAccessor.class.isAssignableFrom(Viewport.class)) {
            throw new AssertionError("Sodium's rear-view viewport hook did not apply");
        }

        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            final HUD hud = context.computeOnClient(client -> ModuleManager.getInstance().active(HUD.class).orElseThrow());
            final HudWidget miniHud = widget(hud, "minihud");
            final HudWidget xaero = widget(hud, "xaero");
            final HudWidget rear = widget(hud, "rear-view");
            final Placement text = miniHud.placement();
            final Placement camera = rear.placement();
            context.runOnClient(client -> {
                if (!text.visible()) miniHud.place(text.toggled());
                if (!camera.visible()) rear.place(camera.toggled());
            });
            try {
                context.waitFor(client -> drawn(miniHud));
                context.waitFor(client -> drawn(xaero));
                context.waitFor(client -> drawn(rear) && RearViewRenderer.INSTANCE.texture() != null
                        && SodiumWorldRenderer.instance().getVisibleChunkCount() > 0);
                // Allow the HUD reveal and minimap's first terrain update to finish before capture.
                context.waitTicks(10);
                context.takeScreenshot("hud-integrations");
            } finally {
                context.runOnClient(client -> {
                    miniHud.place(text);
                    rear.place(camera);
                });
            }
        }
    }

    private static HudWidget widget(HUD hud, String id) {
        return hud.layout().widgets().stream().filter(widget -> widget.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing HUD widget " + id));
    }

    private static boolean drawn(HudWidget widget) {
        return widget.active() && widget.width() > 0 && widget.height() > 0;
    }
}
