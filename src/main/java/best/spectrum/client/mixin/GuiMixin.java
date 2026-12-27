/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.HudRenderEvent;
import best.spectrum.client.event.InGameOverlayRenderEvent;
import best.spectrum.client.event.InGameOverlayRenderEvent.Layer;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GuiMixin {
    @Shadow @Final public Hud hud;
    @Shadow @Final private Minecraft minecraft;
    @Shadow public abstract Screen screen();

    @Inject(method = "setScreen", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/gui/Gui;screen:Lnet/minecraft/client/gui/screens/Screen;"))
    private void spectrum$checkClickGuiScreen(Screen screen, CallbackInfo callback) {
        if (screen != null) {
            ModuleManager.onInputLost();
        }
        ClickGuiController.checkBaseGestureContext(minecraft);
    }

    @Inject(method = "setOverlay", at = @At("RETURN"))
    private void spectrum$checkClickGuiOverlay(Overlay overlay, CallbackInfo callback) {
        if (overlay != null) {
            ModuleManager.onInputLost();
        }
        ClickGuiController.checkBaseGestureContext(minecraft);
    }

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void spectrum$updateClickGui(DeltaTracker deltaTracker, boolean renderLevel, boolean gameLoadFinished,
                                         CallbackInfo callback) {
        ClickGuiController.update(minecraft);
    }

    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;applyCursor(Lcom/mojang/blaze3d/platform/Window;)V"))
    private boolean spectrum$applyBaseCursor(GuiGraphicsExtractor graphics, Window window) {
        return !ClickGuiController.isActive();
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;getScaledXPos(Lcom/mojang/blaze3d/platform/Window;)D"))
    private double spectrum$baseMouseX(MouseHandler mouse, Window window, Operation<Double> original) {
        return ClickGuiController.baseMouseX(original.call(mouse, window), window);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/MouseHandler;getScaledYPos(Lcom/mojang/blaze3d/platform/Window;)D"))
    private double spectrum$baseMouseY(MouseHandler mouse, Window window, Operation<Double> original) {
        return ClickGuiController.baseMouseY(original.call(mouse, window), window);
    }

    @Inject(method = "extractRenderState", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
            shift = At.Shift.AFTER
    ))
    private void spectrum$renderWorldOverlays(DeltaTracker deltaTracker, boolean renderLevel, boolean gameLoadFinished,
                                              CallbackInfo callback, @Local GuiGraphicsExtractor graphics) {
        if (screen() instanceof LevelLoadingScreen) return;
        EventManager.getInstance().post(new InGameOverlayRenderEvent(graphics, deltaTracker, Layer.BEHIND_SCREEN));
    }

    // MaLiLib extracts its info lines at TAIL with the default injection order (1000).
    @Inject(method = "extractRenderState", at = @At("RETURN"), order = 1100)
    private void spectrum$renderHud(DeltaTracker deltaTracker, boolean renderLevel, boolean gameLoadFinished,
                                    CallbackInfo callback, @Local GuiGraphicsExtractor graphics) {
        if (minecraft.level == null || minecraft.player == null) return;

        // Screens can blur or cover every earlier layer, including the vanilla HUD.
        graphics.nextStratum();
        final EventManager events = EventManager.getInstance();
        events.post(new InGameOverlayRenderEvent(graphics, deltaTracker, Layer.ABOVE_SCREEN));
        if (!hud.isHidden()) {
            events.post(new HudRenderEvent(graphics, deltaTracker));
        }
    }
}
