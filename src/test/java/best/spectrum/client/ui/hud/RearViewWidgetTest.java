/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget.Size;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RearViewWidgetTest {
    private final RearViewWidget view = new RearViewWidget();

    @Test
    void rearViewAndPitchLockAreOptIn() {
        final HudWidget widget = view.widget();
        assertFalse(widget.placement().visible());
        final BooleanSetting lock = (BooleanSetting) setting("lock-pitch");
        assertFalse(lock.get());

        widget.place(widget.placement().toggled());
        lock.set(true);
        widget.reset();
        assertFalse(widget.placement().visible());
        assertFalse(lock.get());
    }

    @Test
    void matchesWindowUntilOverriddenAndResetsToTopCenter() {
        final HudWidget widget = view.widget();
        assertEquals(Region.TOP_CENTER, widget.placement().region());
        assertRatio(16f / 9, view.imageSize(1280, 720));
        assertRatio(.75f, view.imageSize(600, 800));

        final DoubleSetting ratio = (DoubleSetting) setting("aspect-ratio");
        assertFalse(ratio.isVisible());
        ((BooleanSetting) setting("match-window")).set(false);
        assertTrue(ratio.isVisible());
        ratio.set(3D);
        assertRatio(3, view.imageSize(1280, 720));
        assertRatio(3, view.imageSize(600, 800));

        widget.place(widget.placement().tiled(Region.BOTTOM_CENTER));
        widget.reset();
        assertEquals(Region.TOP_CENTER, widget.placement().region());
        assertRatio(4f / 3, view.imageSize(800, 600));
    }

    @Test
    void borderAndRoundingHaveIndependentControls() {
        ((BooleanSetting) setting("border")).set(false);
        assertFalse(setting("border-width").isVisible());
        assertFalse(setting("border-color").isVisible());
        assertTrue(setting("radius").isVisible());

        ((BooleanSetting) setting("border")).set(true);
        ((BooleanSetting) setting("rounded")).set(false);
        assertTrue(setting("border-width").isVisible());
        assertTrue(setting("border-color").isVisible());
        assertFalse(setting("radius").isVisible());
    }

    private Setting<?> setting(String id) {
        return view.widget().settings().stream().filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    private static void assertRatio(float ratio, Size size) {
        assertEquals(ratio, size.width() / size.height(), .0001f);
    }
}
