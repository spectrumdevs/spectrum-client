/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.input;

import best.spectrum.client.module.ModuleManager;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;

import static com.mojang.blaze3d.platform.InputConstants.PRESS;
import static com.mojang.blaze3d.platform.InputConstants.RELEASE;

public final class ModuleInput {
    private ModuleInput() {
    }

    public static boolean isGameplayInput(Minecraft minecraft, long window) {
        return window != 0 && window == minecraft.getWindow().handle() && minecraft.isWindowActive()
                && minecraft.player != null && minecraft.level != null
                && minecraft.gui.screen() == null && minecraft.gui.overlay() == null;
    }

    public static void onKeyboard(ModuleManager manager, int action, KeyEvent event) {
        if (event.repeat()) return;
        handle(manager, action, InputConstants.getKey(event), event.modifiers());
    }

    public static void onMouse(ModuleManager manager, int action, MouseButtonInfo event) {
        handle(manager, action, InputConstants.Type.MOUSE.getOrCreate(event.button()), event.modifiers());
    }

    private static void handle(ModuleManager manager, int action, InputConstants.Key key, int modifiers) {
        if (action == PRESS) {
            manager.dispatchKeybind(Keybind.fromInput(key, modifiers));
        } else if (action == RELEASE) {
            manager.releaseKeybind(key, modifiers);
        }
    }
}
