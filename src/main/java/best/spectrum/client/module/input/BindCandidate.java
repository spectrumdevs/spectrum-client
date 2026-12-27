/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.input;

import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;

public final class BindCandidate {
    public enum Result { WAITING, CANCELLED, RESERVED, ACCEPTED }

    private Keybind bind;
    private String conflict;

    public static boolean acceptsButton(int button) {
        return button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT;
    }

    public static boolean isEditKey(int key) {
        return key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_DELETE
                || key == InputConstants.KEY_BACKSPACE;
    }

    public void press(Key key, int modifiers) {
        if (InputConstants.UNKNOWN.equals(key)) return;
        if (key.getType() == InputConstants.Type.MOUSE && !acceptsButton(key.getValue())) return;
        // A modifier alone is bindable until a chord supplies its main key or mouse button.
        if (bind == null || Keybind.modifierMask(bind.key()) != 0
                || key.getType() == InputConstants.Type.KEYBOARD && isEditKey(key.getValue())) {
            conflict = null;
            bind = Keybind.fromInput(key, modifiers);
        }
    }

    public Result release(Key key) {
        if (bind == null || !key.equals(bind.key())) return Result.WAITING;
        final boolean keyboard = key.getType() == InputConstants.Type.KEYBOARD;
        if (keyboard && isEditKey(key.getValue())) {
            if (key.getValue() == InputConstants.KEY_ESCAPE) return Result.CANCELLED;
            bind = Keybind.UNBOUND;
        } else if (ClickGuiController.isOpener(key)) {
            conflict = "Reserved for ClickGUI";
        } else if (keyboard && Keybind.opensChat(key.getValue(), bind.modifiers())) {
            conflict = "Period opens chat";
        }
        if (conflict != null) {
            bind = null;
            return Result.RESERVED;
        }
        return Result.ACCEPTED;
    }

    public String conflict() {
        return conflict;
    }

    public Keybind bind() {
        return bind;
    }
}
