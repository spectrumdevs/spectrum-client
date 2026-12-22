/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.compat.HudHook;
import best.spectrum.client.compat.HudIntegrations;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import xaero.hud.Hud;
import xaero.hud.minimap.BuiltInHudModules;
import xaero.hud.module.HudModule;
import xaero.hud.render.HudRenderer;
import xaero.hud.render.module.ModuleRenderContext;

@Pseudo
@Mixin(targets = "xaero.hud.render.HudRenderer", remap = false)
abstract class HudRendererMixin implements HudHook {
    @WrapWithCondition(method = "render", at = @At(value = "INVOKE", target = "Lxaero/hud/render/HudRenderer;renderModule(Lxaero/hud/module/HudModule;Lxaero/hud/Hud;Lxaero/hud/render/module/ModuleRenderContext;Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V"))
    private boolean spectrum$nativePosition(HudRenderer renderer, HudModule<?> module, Hud hud, ModuleRenderContext context, GuiGraphicsExtractor graphics, float partial) {
        return module != BuiltInHudModules.MINIMAP || !HudIntegrations.adopted("xaero");
    }
}
