/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.setting;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SettingTest {
    private final List<Integer> changes = new ArrayList<>();
    private final IntSetting scale = IntSetting.builder("scale").bounds(0, 100)
            .defaultValue(25).onChange(this::recordChange).build();

    private void recordChange() {
        changes.add(scale.get());
    }

    @Test
    void cancellingAPreviewRestoresTheLastCommitWithoutAnotherCallback() {
        scale.set(40);
        scale.preview(60);
        scale.preview(75);
        assertEquals(75, scale.get());

        scale.clearPreview();
        assertEquals(40, scale.get());
        assertEquals(List.of(40), changes);
    }

    @Test
    void commitAndResetReplaceThePreviewBeforeNotifyingLinkedSettings() {
        scale.preview(60);
        scale.set(60);
        scale.clearPreview();
        assertEquals(60, scale.get());

        scale.preview(90);
        scale.reset();
        assertEquals(25, scale.get());
        assertEquals(List.of(60, 25), changes);
    }

    @Test
    void invalidInputCannotReplaceThePreviewOrTheCommittedValue() {
        scale.preview(100);
        assertThrows(IllegalArgumentException.class, () -> scale.preview(101));
        assertThrows(IllegalArgumentException.class, () -> scale.set(-1));
        assertEquals(100, scale.get());
        scale.clearPreview();
        assertEquals(25, scale.get());
        assertEquals(List.of(), changes);
    }
}
