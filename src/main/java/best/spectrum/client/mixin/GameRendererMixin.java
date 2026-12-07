/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.RendererShutdownEvent;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.util.render.GuiCompositor;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Unique
    private GuiCompositor spectrum$clickGuiCompositor;

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V", shift = At.Shift.AFTER))
    private void spectrum$renderClickGui(CallbackInfo ci) {
        if (!ClickGuiController.isActive()) {
            return;
        }
        GameRenderer gameRenderer = (GameRenderer) (Object) this;
        if (spectrum$clickGuiCompositor == null) {
            spectrum$clickGuiCompositor = new GuiCompositor(gameRenderer);
        }
        spectrum$clickGuiCompositor.render(minecraft, gameRenderer, ClickGuiController.scalePercent(), ClickGuiController::paint);
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void spectrum$reloadClickGui(ResourceManager resources, CallbackInfo ci) {
        if (RenderSystem.isOnRenderThread()) {
            spectrum$closeCompositor();
        } else {
            minecraft.execute(this::spectrum$closeCompositor);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void spectrum$shutdownRenderer(CallbackInfo ci) {
        EventManager.getInstance().post(new RendererShutdownEvent());
        spectrum$closeCompositor();
    }

    @Unique
    private void spectrum$closeCompositor() {
        if (spectrum$clickGuiCompositor != null) {
            spectrum$clickGuiCompositor.close();
            spectrum$clickGuiCompositor = null;
        }
        FontRenderer.close();
    }
}
