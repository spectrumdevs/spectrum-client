/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.compat.HudHook;
import best.spectrum.client.compat.xaero.XaeroWidget;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import xaero.common.minimap.render.MinimapRenderer;
import xaero.hud.minimap.module.MinimapSession;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.module.MinimapRenderer", remap = false)
abstract class MinimapRendererMixin implements HudHook {
    @WrapOperation(method = "render(Lxaero/hud/minimap/module/MinimapSession;Lxaero/hud/render/module/ModuleRenderContext;Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V",
            at = @At(value = "INVOKE", target = "Lxaero/common/minimap/render/MinimapRenderer;renderOutsidePip(Lxaero/hud/minimap/module/MinimapSession;IIIIDFIFLnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void spectrum$measureReadouts(MinimapRenderer renderer, MinimapSession session, int x, int y,
                                          int screenWidth, int screenHeight, double guiScale, float mapScale,
                                          int mapWidth, float partialTick, GuiGraphicsExtractor graphics,
                                          Operation<Void> original) {
        // Only reached when Xaero accepted the map and submitted its picture-in-picture state.
        if (graphics instanceof XaeroWidget.Readouts readouts) {
            mapWidth = readouts.begin(session, x, y);
            x = 0;
            y = readouts.top();
            screenHeight = mapWidth * 2;
            mapScale = (float) guiScale;
        }
        original.call(renderer, session, x, y, screenWidth, screenHeight, guiScale, mapScale, mapWidth,
                partialTick, graphics);
    }
}
