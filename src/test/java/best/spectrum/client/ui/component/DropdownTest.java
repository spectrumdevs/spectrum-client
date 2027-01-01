/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.util.animation.AnimationManager;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.KEY_BACKSPACE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_ALT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DropdownTest {
    @Test
    void deletesLastWordAfterMovingBackToEndOfFilter() {
        final Dropdown<String> picker = new Dropdown<>("Filter entities", List.of("Zombie Villager"),
                value -> value, value -> value, value -> {});
        final Context context = new Context();
        picker.charTyped(context, "zombie villager");
        picker.keyPressed(context, new KeyEvent(KEY_LEFT, 0, 0, false));
        picker.keyPressed(context, new KeyEvent(KEY_RIGHT, 0, 0, false));

        final int modifier = InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY ? MOD_ALT : MOD_CONTROL;
        assertTimeoutPreemptively(Duration.ofSeconds(1),
                () -> picker.keyPressed(context, new KeyEvent(KEY_BACKSPACE, 0, modifier, false)));
        assertEquals("zombie ", picker.choiceList().filter());
    }

    @Test
    void filteringOutAllRowsDuringADragStillAllowsRelease() {
        final Dropdown<String> picker = new Dropdown<>("Search", List.of("A", "B", "C", "D", "E", "F"),
                value -> value, value -> value, value -> {});
        final Context context = new Context();
        picker.layout(0, 0, 120);
        picker.sample(context);

        assertTrue(picker.mousePressed(context, 112, 38, MOUSE_BUTTON_LEFT, 0));
        assertTrue(context.captured);
        assertTrue(picker.charTyped(context, "zzz"));
        assertTrue(picker.mouseDragged(context, 112, 39, MOUSE_BUTTON_LEFT, 0));
        assertTrue(picker.mouseReleased(context, 112, 39, MOUSE_BUTTON_LEFT, 0));
        assertFalse(context.captured);
    }

    private static final class Context implements SettingControl.Context {
        private boolean captured;

        public void capture(SettingControl control) {
            captured = true;
        }

        public void releaseCapture(SettingControl control) {
            captured = false;
        }

        public AnimationManager animations() {
            return new AnimationManager();
        }

        public boolean focused(SettingControl control) {
            return true;
        }

        public void focus(SettingControl control) {}
        public void commit() {}
        public String clipboard() { return ""; }
        public void clipboard(String text) {}
    }
}
