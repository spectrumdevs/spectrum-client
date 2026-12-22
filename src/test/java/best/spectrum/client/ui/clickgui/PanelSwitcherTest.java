/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import net.minecraft.client.input.KeyEvent;
import org.junit.jupiter.api.Test;

import static com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PanelSwitcherTest {
    @Test
    void switchesWithEitherModifierAndLeavesBothFocusDirectionsAvailable() {
        assertTrue(PanelSwitcher.matchesShortcut(tab(MOD_SHIFT)));
        assertTrue(PanelSwitcher.matchesShortcut(tab(MOD_CONTROL)));
        assertFalse(PanelSwitcher.matchesShortcut(tab(0)));
        assertFalse(PanelSwitcher.matchesShortcut(tab(MOD_CONTROL | MOD_SHIFT)));
    }

    private static KeyEvent tab(int modifiers) {
        return new KeyEvent(KEY_TAB, '\t', modifiers, false);
    }
}
