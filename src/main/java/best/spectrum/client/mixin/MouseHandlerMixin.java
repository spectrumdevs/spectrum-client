/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.MouseInputEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.input.BindCapture;
import best.spectrum.client.module.input.ModuleInput;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.util.SmoothDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.PRESS;
import static com.mojang.blaze3d.platform.InputConstants.RELEASE;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private SmoothDouble smoothTurnX;
    @Shadow @Final private SmoothDouble smoothTurnY;
    @Shadow private double xpos;
    @Shadow private double ypos;
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;
    @Shadow private boolean ignoreFirstMove;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void spectrum$discardMotionOnLockChange(CallbackInfo callback) {
        RotationManager.getInstance().onMouseLockChanged(() -> {
            if (minecraft.mouseHandler.isMouseGrabbed()) {
                accumulatedDX = 0;
                accumulatedDY = 0;
            }
            smoothTurnX.reset();
            smoothTurnY.reset();
        });
    }

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void spectrum$lockLook(CallbackInfo callback) {
        if (RotationManager.getInstance().isMouseLocked()) {
            callback.cancel();
        }
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void spectrum$onButton(long window, MouseButtonInfo event, int action, CallbackInfo ci) {
        if (window != 0 && window == minecraft.getWindow().handle()
                && ClickGuiController.mouseButton(minecraft, action, event)) {
            minecraft.getFramerateLimitTracker().onInputReceived();
            ci.cancel();
            return;
        }
        if (window == minecraft.getWindow().handle() && BindCapture.mouse(action, event)) {
            ci.cancel();
            return;
        }
        if (action == PRESS && window != 0 && window == minecraft.getWindow().handle()) {
            ClickGuiController.trackBaseMousePress(minecraft, event.button());
        }
        if (ModuleInput.isGameplayInput(minecraft, window)) {
            ModuleInput.onMouse(ModuleManager.getInstance(), action, event);
        }
        EventManager.getInstance().post(new MouseInputEvent(event, action));
    }

    @Inject(method = "onButton", at = @At("RETURN"))
    private void spectrum$afterButton(long window, MouseButtonInfo event, int action, CallbackInfo callback) {
        if (action == RELEASE && window != 0 && window == minecraft.getWindow().handle()) {
            ClickGuiController.afterBaseMouseRelease(minecraft, event.button());
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void spectrum$onScroll(long window, double horizontal, double vertical, CallbackInfo callback) {
        if (window != 0 && window == minecraft.getWindow().handle()
                && ClickGuiController.mouseScrolled(minecraft, horizontal, vertical)) {
            minecraft.getFramerateLimitTracker().onInputReceived();
            callback.cancel();
        }
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void spectrum$onMove(long window, double x, double y, double dx, double dy, CallbackInfo callback) {
        if (window == 0 || window != minecraft.getWindow().handle() || !ClickGuiController.isActive()) {
            return;
        }
        ClickGuiController.update(minecraft);
        if (!ClickGuiController.isActive()) {
            return;
        }
        xpos = x;
        ypos = y;
        if (ignoreFirstMove) {
            ignoreFirstMove = false;
        } else {
            minecraft.getFramerateLimitTracker().onInputReceived();
            ClickGuiController.mouseMoved(minecraft, x, y);
        }
        callback.cancel();
    }

    @Inject(method = "handleAccumulatedMovement", at = @At("HEAD"))
    private void spectrum$discardBaseMotion(CallbackInfo callback) {
        if (ClickGuiController.isActive()) {
            accumulatedDX = 0;
            accumulatedDY = 0;
        }
    }

    @Inject(method = "onDrop", at = @At("HEAD"), cancellable = true)
    private void spectrum$onDrop(List<String> files, CallbackInfo callback) {
        if (ClickGuiController.isActive()) {
            callback.cancel();
        }
    }
}
