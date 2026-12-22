/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.compat.HudHook;
import best.spectrum.client.compat.HudIntegrations;
import best.spectrum.client.compat.xaero.XaeroWidget;
import best.spectrum.client.util.render.font.FontRenderer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import xaero.hud.minimap.render.MinimapPipRenderState;

@Pseudo
@Mixin(targets = "xaero.hud.minimap.render.MinimapPipRenderer", remap = false)
abstract class MinimapPipRendererMixin implements HudHook {
    @WrapMethod(method = "prepare(Lxaero/hud/minimap/render/MinimapPipRenderState;Lnet/minecraft/client/renderer/state/gui/GuiRenderState;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;I)V")
    private void spectrum$prepareMap(MinimapPipRenderState map, GuiRenderState target, FeatureRenderDispatcher dispatcher, int guiScale, Operation<Void> original) {
        if (HudIntegrations.adopted("xaero") && HudIntegrations.content("xaero") instanceof XaeroWidget widget && widget.owns(map)) {
            FontRenderer.withHudFont(() -> original.call(map, widget.texture(), dispatcher, guiScale));
        } else {
            original.call(map, target, dispatcher, guiScale);
        }
    }
}
