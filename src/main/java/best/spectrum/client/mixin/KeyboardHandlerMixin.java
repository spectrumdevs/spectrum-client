/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.KeyboardInputEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.input.BindCapture;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.input.ModuleInput;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.PreeditEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private long debugCrashKeyTime;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void spectrum$onKeyPress(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (window != 0 && window == minecraft.getWindow().handle()
                && ClickGuiController.key(minecraft, action, event)) {
            debugCrashKeyTime = -1;
            minecraft.getFramerateLimitTracker().onInputReceived();
            ci.cancel();
            return;
        }
        if (window == minecraft.getWindow().handle() && BindCapture.keyboard(action, event)) {
            ci.cancel();
            return;
        }
        if (ModuleInput.isGameplayInput(minecraft, window)) {
            if (action == InputConstants.PRESS && !event.repeat() && Keybind.opensChat(event.key(), event.modifiers())) {
                minecraft.gui.setScreen(new ChatScreen(String.valueOf(ConfigManager.getInstance().prefix()), false));
                ci.cancel();
            } else {
                ModuleInput.onKeyboard(ModuleManager.getInstance(), action, event);
            }
        }
        EventManager.getInstance().post(new KeyboardInputEvent(event, action));
    }

    @Inject(method = "textInput", at = @At("HEAD"), cancellable = true)
    private void spectrum$onTextInput(long window, String text, CallbackInfo callback) {
        if (window != 0 && window == minecraft.getWindow().handle() && ClickGuiController.textInput(minecraft, text)) {
            callback.cancel();
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void spectrum$onCharTyped(long window, CharacterEvent event, CallbackInfo callback) {
        if (window != 0 && window == minecraft.getWindow().handle() && ClickGuiController.charTyped(minecraft, event)) {
            callback.cancel();
        }
    }

    @Inject(method = "textEditing", at = @At("HEAD"), cancellable = true)
    private void spectrum$onTextEditing(long window, PreeditEvent event, CallbackInfo callback) {
        if (window != 0 && window == minecraft.getWindow().handle() && ClickGuiController.preedit(minecraft, event)) {
            callback.cancel();
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void spectrum$clearBaseDebugShortcut(CallbackInfo callback) {
        if (ClickGuiController.isActive()) {
            debugCrashKeyTime = -1;
        }
    }
}
