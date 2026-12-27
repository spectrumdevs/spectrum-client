/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.input;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

public final class BindCapture {
    private static final Set<Key> PRESSED = new HashSet<>();
    private static Module target;
    private static BindCandidate candidate;
    private static boolean awaitingEnter;
    private static boolean gameplayStarted;

    private BindCapture() {}

    public static boolean isActive() {
        return target != null;
    }

    public static void start(Module module) {
        target = module;
        candidate = new BindCandidate();
        awaitingEnter = true;
        gameplayStarted = false;
        PRESSED.clear();
        ChatFormatter.info("Bind " + module.name() + " with a key, middle click, or side button. "
                + "Escape cancels. Delete or Backspace clears the bind.");
    }

    public static void tick(Minecraft minecraft) {
        if (target == null) return;
        if (ModuleInput.isGameplayInput(minecraft, minecraft.getWindow().handle())) {
            gameplayStarted = true;
        } else if (gameplayStarted) {
            cancel();
        }
    }

    public static boolean keyboard(int action, KeyEvent event) {
        if (target == null || !validContext()) return false;
        if (awaitingEnter) {
            if (action == InputConstants.RELEASE
                    && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
                awaitingEnter = false;
            }
            return action != InputConstants.RELEASE;
        }
        if (event.repeat()) return true;
        return capture(action, InputConstants.getKey(event), event.modifiers());
    }

    public static boolean mouse(int action, MouseButtonInfo event) {
        if (target == null || !validContext()) return false;
        if (awaitingEnter) return action != InputConstants.RELEASE;
        return capture(action, InputConstants.Type.MOUSE.getOrCreate(event.button()), event.modifiers());
    }

    private static boolean capture(int action, Key key, int modifiers) {
        if (action == InputConstants.PRESS) {
            PRESSED.add(key);
            candidate.press(key, modifiers);
        } else if (action == InputConstants.RELEASE) {
            // Let Minecraft release keys held before capture started.
            if (!PRESSED.remove(key)) return false;
            switch (candidate.release(key)) {
                case ACCEPTED -> finish(candidate.bind());
                case CANCELLED -> cancel();
                case RESERVED -> ChatFormatter.error(candidate.conflict() + ". Choose another key.");
                case WAITING -> {}
            }
        }
        return true;
    }

    private static boolean validContext() {
        final Minecraft minecraft = Minecraft.getInstance();
        if (ModuleInput.isGameplayInput(minecraft, minecraft.getWindow().handle())) {
            gameplayStarted = true;
            return true;
        }
        cancel();
        return false;
    }

    private static void cancel() {
        target = null;
        ChatFormatter.info("Bind capture cancelled.");
    }

    private static void finish(Keybind bind) {
        final Module module = target;
        target = null;
        ModuleManager.getInstance().setKeybind(module, bind);
        try {
            ConfigManager.getInstance().saveActive();
            ChatFormatter.success(bind.isBound() ? "Bound " + module.name() + " to " + bind.describe(" + ") + "."
                    : "Cleared bind for " + module.name() + ".");
        } catch (IOException failure) {
            SpectrumClient.LOGGER.error("Could not save bind for {}", module.id(), failure);
            ChatFormatter.error("Bind changed, but could not save the active config.");
        }
    }
}
