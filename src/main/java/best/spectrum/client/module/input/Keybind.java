/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.input;

import com.mojang.blaze3d.platform.InputConstants;

import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;

import static com.mojang.blaze3d.platform.InputConstants.MOD_ALT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SUPER;

public record Keybind(InputConstants.Key key, int modifiers) {
    public enum Mode { TOGGLE, HOLD }

    private static final int MODIFIER_MASK = MOD_CONTROL | MOD_ALT | MOD_SHIFT | MOD_SUPER;
    public static final Keybind UNBOUND = new Keybind(InputConstants.UNKNOWN, 0);

    public Keybind {
        Objects.requireNonNull(key);
        if ((modifiers & ~MODIFIER_MASK) != 0) {
            throw new IllegalArgumentException("Unsupported keybind modifiers: " + modifiers);
        }
        if (InputConstants.UNKNOWN.equals(key) && modifiers != 0) {
            throw new IllegalArgumentException("An unbound key cannot have modifiers");
        }
        // SDL reports left and right separately, but a chord accepts either side.
        modifiers = normalize(modifiers, MOD_CONTROL) | normalize(modifiers, MOD_ALT)
                | normalize(modifiers, MOD_SHIFT) | normalize(modifiers, MOD_SUPER);
    }

    public boolean isBound() {
        return !InputConstants.UNKNOWN.equals(key);
    }

    public boolean releasedBy(InputConstants.Key released, int remainingModifiers) {
        // A chord ends when its main key or the last side of a required modifier goes up.
        final int modifier = modifierMask(released);
        return key.equals(released) || (modifiers & modifier) != 0 && (remainingModifiers & modifier) == 0;
    }

    public String label() {
        return "[" + describe("+").toUpperCase(Locale.ROOT) + "]";
    }

    String describe(String separator) {
        final StringJoiner keys = new StringJoiner(separator);
        if ((modifiers & MOD_CONTROL) != 0) {
            keys.add("Ctrl");
        }
        if ((modifiers & MOD_ALT) != 0) {
            keys.add("Alt");
        }
        if ((modifiers & MOD_SHIFT) != 0) {
            keys.add("Shift");
        }
        if ((modifiers & MOD_SUPER) != 0) {
            keys.add("Super");
        }
        return keys.add(key.getDisplayName().getString()).toString();
    }

    public static boolean opensChat(int key, int modifiers) {
        return key == InputConstants.KEY_PERIOD && (modifiers & MODIFIER_MASK) == 0;
    }

    static Keybind fromInput(InputConstants.Key key, int modifiers) {
        if (InputConstants.UNKNOWN.equals(key)) return UNBOUND;
        return new Keybind(key, modifiers & MODIFIER_MASK & ~modifierMask(key));
    }

    static int modifierMask(InputConstants.Key key) {
        if (key.getType() != InputConstants.Type.KEYBOARD) return 0;
        return switch (key.getValue()) {
            case InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL -> MOD_CONTROL;
            case InputConstants.KEY_LALT, InputConstants.KEY_RALT -> MOD_ALT;
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> MOD_SHIFT;
            case InputConstants.KEY_LGUI, InputConstants.KEY_RGUI -> MOD_SUPER;
            default -> 0;
        };
    }

    private static int normalize(int modifiers, int mask) {
        return (modifiers & mask) == 0 ? 0 : mask;
    }
}
