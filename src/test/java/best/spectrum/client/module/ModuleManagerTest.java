/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.input.Keybind;
import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleManagerTest {
    private static final Keybind SHORTCUT = new Keybind(InputConstants.Type.MOUSE.getOrCreate(3), 0);
    private final List<String> lifecycle = new ArrayList<>();
    private final ModuleManager manager = new ModuleManager(new Registry());
    private final Probe original = manager.find(Probe.class).orElseThrow();
    private final Probe first = addClone(5);
    private final Probe second = addClone(2);

    private Probe addClone(int number) {
        final Probe clone = (Probe) manager.createClone(original, number);
        manager.addClone(clone);
        return clone;
    }

    @AfterEach
    void unregister() {
        manager.modules().forEach(EventManager.getInstance()::unregister);
    }

    @Test
    void eachSwitchFinishesCleanupBeforeEnablingTheNextCopy() {
        manager.setEnabled(original, true);
        manager.setEnabled(first, true);
        manager.setEnabled(second, true);
        manager.setEnabled(original, true);
        manager.setEnabled(first, false);

        assertEquals(List.of("+probe", "-probe", "+probe-5", "-probe-5", "+probe-2", "-probe-2", "+probe"), lifecycle);
        assertEquals(original, manager.active(Probe.class).orElseThrow());
        assertFalse(first.isEnabled());
        assertFalse(second.isEnabled());
    }

    @Test
    void disablingOrRemovingTheActiveCloneLeavesTheFamilyOff() {
        manager.setEnabled(first, true);
        manager.setEnabled(first, false);
        assertTrue(manager.active(Probe.class).isEmpty());

        manager.setEnabled(second, true);
        manager.removeClone(second);
        assertEquals(List.of("+probe-5", "-probe-5", "+probe-2", "-probe-2"), lifecycle);
        assertTrue(manager.active(Probe.class).isEmpty());
        assertFalse(second.isEnabled());
        assertThrows(IllegalArgumentException.class, () -> manager.setEnabled(second, true));
    }

    @Test
    void failedReplacementRestoresThePreviousOwner() {
        manager.setEnabled(first, true);
        second.failEnable = true;
        assertThrows(IllegalStateException.class, () -> manager.setEnabled(second, true));

        assertEquals(List.of("+probe-5", "-probe-5", "+probe-2", "+probe-5"), lifecycle);
        assertEquals(first, manager.active(Probe.class).orElseThrow());
        assertFalse(second.isEnabled());
    }

    @Test
    void failedCleanupKeepsThePreviousOwnerAndDoesNotStartTheReplacement() {
        manager.setEnabled(original, true);
        original.failDisable = true;
        assertThrows(IllegalStateException.class, () -> manager.setEnabled(first, true));

        assertEquals(List.of("+probe", "-probe"), lifecycle);
        assertEquals(original, manager.active(Probe.class).orElseThrow());
        assertFalse(first.isEnabled());
    }

    @Test
    void sharedShortcutTargetsTheEnabledMatchOrTheFirstMatchInRegistryOrder() {
        manager.setKeybind(first, SHORTCUT);
        manager.setKeybind(second, SHORTCUT);
        manager.setEnabled(original, true);
        assertEquals(List.of(first), manager.keybindTargets(SHORTCUT));

        manager.setEnabled(second, true);
        assertEquals(List.of(second), manager.keybindTargets(SHORTCUT));
        manager.setEnabled(second, false);
        manager.setKeybind(original, SHORTCUT);
        assertEquals(List.of(original), manager.keybindTargets(SHORTCUT));
    }

    @Test
    void exactChordBeatsBareFallbackEvenWhenTheBareCopyIsActive() {
        final Keybind chord = new Keybind(SHORTCUT.key(), InputConstants.MOD_CONTROL);
        manager.setKeybind(original, SHORTCUT);
        manager.setEnabled(original, true);
        assertEquals(List.of(original), manager.keybindTargets(chord));

        manager.setKeybind(first, chord);
        assertEquals(List.of(first), manager.keybindTargets(chord));
        assertEquals(List.of(original), manager.keybindTargets(SHORTCUT));
        assertTrue(manager.keybindTargets(Keybind.UNBOUND).isEmpty());
    }

    private final class Registry extends ModuleRegistry {
        private Registry() {
            super(ModuleCategory.MISC);
            register(Probe::new);
        }
    }

    private final class Probe extends Module {
        private boolean failEnable;
        private boolean failDisable;

        private Probe() {
            super("Probe", "Records lifecycle changes");
        }

        @Override
        protected void onEnable() {
            lifecycle.add("+" + id());
            if (failEnable) {
                throw new IllegalStateException("Cannot enable");
            }
        }

        @Override
        protected void onDisable() {
            lifecycle.add("-" + id());
            if (failDisable) {
                throw new IllegalStateException("Cannot disable");
            }
        }
    }
}
