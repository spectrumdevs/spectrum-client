/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.input;

import best.spectrum.client.module.input.BindCandidate.Result;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import net.minecraft.client.KeyMapping;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
import static com.mojang.blaze3d.platform.InputConstants.Type.MOUSE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KeybindTest {
    private final BindCandidate candidate = new BindCandidate();
    private final Key control = KEYBOARD.getOrCreate(InputConstants.KEY_LCONTROL);
    private final Key shift = KEYBOARD.getOrCreate(InputConstants.KEY_RSHIFT);
    private final Key letter = KEYBOARD.getOrCreate(InputConstants.KEY_P);

    @Test
    void releasingModifiersFirstKeepsTheOriginalChord() {
        candidate.press(control, MOD_CONTROL);
        candidate.press(shift, MOD_CONTROL | MOD_SHIFT);
        candidate.press(letter, MOD_CONTROL | MOD_SHIFT);
        assertEquals(Result.WAITING, candidate.release(shift));
        assertEquals(Result.WAITING, candidate.release(control));
        assertEquals(Result.ACCEPTED, candidate.release(letter));
        assertEquals(new Keybind(letter, MOD_CONTROL | MOD_SHIFT), candidate.bind());
    }

    @Test
    void aModifierCanBeTheMainKeyWithoutRequiringItselfAsAModifier() {
        candidate.press(control, MOD_CONTROL);
        candidate.press(shift, MOD_CONTROL | MOD_SHIFT);
        assertEquals(Result.WAITING, candidate.release(control));
        assertEquals(Result.ACCEPTED, candidate.release(shift));
        assertEquals(new Keybind(shift, MOD_CONTROL), candidate.bind());
        assertEquals(candidate.bind(), Keybind.fromInput(shift, MOD_CONTROL | MOD_SHIFT));
    }

    @Test
    void escapeCancelsEvenWithAnotherKeyHeld() {
        final Key escape = KEYBOARD.getOrCreate(InputConstants.KEY_ESCAPE);
        candidate.press(letter, 0);
        candidate.press(escape, 0);
        assertEquals(Result.CANCELLED, candidate.release(escape));
    }

    @ParameterizedTest
    @ValueSource(ints = {InputConstants.KEY_DELETE, InputConstants.KEY_BACKSPACE})
    void explicitClearKeysAcceptAnUnboundValue(int key) {
        final Key clear = KEYBOARD.getOrCreate(key);
        candidate.press(clear, 0);
        assertEquals(Result.ACCEPTED, candidate.release(clear));
        assertEquals(Keybind.UNBOUND, candidate.bind());
    }

    @Test
    void modifiedMouseButtonKeepsPressTimeModifiers() {
        final Key sideButton = MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_4);
        candidate.press(control, MOD_CONTROL);
        candidate.press(sideButton, MOD_CONTROL | InputConstants.MOD_CAPS_LOCK);
        assertEquals(Result.WAITING, candidate.release(control));
        assertEquals(Result.ACCEPTED, candidate.release(sideButton));
        assertEquals(new Keybind(sideButton, MOD_CONTROL), candidate.bind());
    }

    @Test
    void clickGuiReservesItsCurrentKeyOrMouseButtonAndAllowsRetry() {
        final KeyMapping opener = new KeyMapping(ClickGuiController.OPEN_KEY_NAME, InputConstants.KEY_RSHIFT,
                KeyMapping.Category.MISC);
        final Key sideButton = MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_4);
        try {
            candidate.press(shift, MOD_SHIFT);
            assertEquals(Result.RESERVED, candidate.release(shift));
            assertNull(candidate.bind());
            assertEquals("Reserved for ClickGUI", candidate.conflict());

            opener.setKey(letter);
            candidate.press(letter, MOD_CONTROL);
            assertEquals(Result.RESERVED, candidate.release(letter));

            opener.setKey(sideButton);
            candidate.press(sideButton, 0);
            assertEquals(Result.RESERVED, candidate.release(sideButton));

            candidate.press(shift, MOD_SHIFT);
            assertEquals(Result.ACCEPTED, candidate.release(shift));
            assertEquals(new Keybind(shift, 0), candidate.bind());
            assertNull(candidate.conflict());
        } finally {
            opener.setKey(InputConstants.UNKNOWN);
        }
    }

    @Test
    void barePeriodIsReservedButModifiedPeriodCanBeCapturedOnRetry() {
        final Key period = KEYBOARD.getOrCreate(InputConstants.KEY_PERIOD);
        candidate.press(period, InputConstants.MOD_NUM_LOCK);
        assertEquals(Result.RESERVED, candidate.release(period));
        candidate.press(period, MOD_SHIFT);
        assertEquals(Result.ACCEPTED, candidate.release(period));
        assertEquals(new Keybind(period, MOD_SHIFT), candidate.bind());
    }
}
