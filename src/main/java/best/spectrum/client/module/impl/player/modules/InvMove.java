/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.mixin.TextInputManagerAccessor;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.input.BindCapture;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import org.lwjgl.sdl.SDLMouse;

public final class InvMove extends Module {
    public InvMove() {
        super("InvMove", "Move while menus are open");
    }

    public static Input movementInput(ClientInput source, Input original) {
        final Minecraft minecraft = Minecraft.getInstance();
        final Screen screen = minecraft.gui.screen();
        final LocalPlayer player = minecraft.player;
        if (screen == null || player == null || source != player.input) return original;
        final InvMove invMove = ModuleManager.getInstance().active(InvMove.class).orElse(null);
        if (invMove == null) return original;

        if (!minecraft.isWindowActive() || minecraft.gui.overlay() != null || capturesInput(minecraft, screen))
            return Input.EMPTY;

        // Read held bindings without changing global key state. Leave Shift available for quick moves.
        final Options keys = minecraft.options;
        return new Input(held(keys.keyUp), held(keys.keyDown), held(keys.keyLeft), held(keys.keyRight),
                held(keys.keyJump), false, held(keys.keySprint));
    }

    private static boolean capturesInput(Minecraft minecraft, Screen screen) {
        if (screen instanceof ChatScreen || screen.isInputCaptured() || BindCapture.isActive()
                || screen instanceof KeyBindsScreen controls && controls.selectedKey != null) return true;
        // The ClickGUI owns text input for its entire session, even between edits.
        if (ClickGuiController.isActive()) return ClickGuiController.capturesInput();
        return ((TextInputManagerAccessor) minecraft.textInputManager()).spectrum$getTextInputOwner() != null;
    }

    private static boolean held(KeyMapping mapping) {
        if (mapping.isUnbound()) return false;
        final InputConstants.Key key = InputConstants.getKey(mapping.saveString());
        return switch (key.getType()) {
            case KEYBOARD -> InputConstants.isKeyDown(key.getValue());
            case MOUSE -> (SDLMouse.SDL_GetMouseState(null, null) & (1 << (key.getValue() - 1))) != 0;
        };
    }
}
