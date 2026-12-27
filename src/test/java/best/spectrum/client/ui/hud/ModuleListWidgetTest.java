/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.TestModules;
import best.spectrum.client.module.impl.client.ClientRegistry;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.impl.combat.modules.backtrack.Backtrack;
import best.spectrum.client.module.impl.player.PlayerRegistry;
import best.spectrum.client.module.impl.render.modules.Animations;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleListWidgetTest {
    private final ModuleManager modules = TestModules.create(new ClientRegistry(), new PlayerRegistry(),
            new ModuleRegistry(ModuleCategory.COMBAT) {
                {
                    register(Backtrack::new);
                }
            },
            new ModuleRegistry(ModuleCategory.RENDER) {
                {
                    register(Animations::new);
                }
            });
    private final HudLayout layout = modules.find(HUD.class).orElseThrow().layout();
    private final HudWidget widget = layout.widgets().stream()
            .filter(tile -> tile.id().equals("module-list")).findFirst().orElseThrow();
    private final ModuleListWidget list = (ModuleListWidget) widget.content();

    @AfterEach
    void unregisterModules() {
        modules.modules().forEach(EventManager.getInstance()::unregister);
    }

    @Test
    void showsAnEditorPlaceholderButNoEmptyListInGame() {
        assertEquals(widget, layout.anchor(Region.TOP_RIGHT));
        assertTrue(labels().isEmpty());
        assertEquals("Module List", list.rows(modules.modules(), true, false).getFirst().name);
    }

    @Test
    void aWiderEntryStartsAtTheEdgeAndLeavesThePreviousRowInPlaceOnItsFirstFrame() {
        modules.setEnabled(modules.find("fast-place").orElseThrow(), true);
        final ModuleListWidget.Row previous = list.rows(modules.modules(), false, false).getFirst();
        final float left = previous.left(true);
        final Module mlg = modules.find("auto-mlg").orElseThrow();
        modules.setEnabled(mlg, true);

        final ModuleListWidget.Row incoming = list.rows(modules.modules(), false, true).getFirst();
        assertEquals(0f, incoming.left(true), .001f);
        assertEquals(-list.measure().width(), incoming.left(false));
        assertEquals(0f, previous.top(HudText.height()));
        assertEquals(left, previous.left(true));

        list.rows(modules.modules(), false, false);
        assertEquals(HudText.height(), previous.top(HudText.height()));
        assertEquals(-list.measure().width(), incoming.left(true));
        assertEquals(0f, incoming.left(false));

        modules.setEnabled(mlg, false);
        list.rows(modules.modules(), false, true);
        modules.setEnabled(mlg, true);
        assertEquals(0f, list.rows(modules.modules(), false, true).getFirst().left(true), .001f);
    }

    @Test
    void entranceFollowsTheAnchorAndTheNearestFreeEdge() {
        assertTrue(list.alignsRight());
        widget.place(widget.placement().tiled(Region.BOTTOM_LEFT));
        assertFalse(list.alignsRight());
        widget.place(new Placement(true, Region.FREE, Flow.COLUMN, .2f, .5f));
        assertFalse(list.alignsRight());
        widget.place(new Placement(true, Region.FREE, Flow.COLUMN, .7f, .5f));
        assertTrue(list.alignsRight());
    }

    @Test
    void ordersByDisplayedWidthAndFollowsTheFirstSingleChoice() {
        final Module mlg = modules.find("auto-mlg").orElseThrow();
        modules.setEnabled(mlg, true);
        modules.setEnabled(modules.find("fast-place").orElseThrow(), true);
        assertEquals(List.of("AutoMLG [Silent]", "FastPlace"), labels());

        final Setting<?> rotation = mlg.groups().getFirst().settings().stream()
                .filter(setting -> setting.id().equals("rotation")).findFirst().orElseThrow();
        selectLast((EnumSetting<?>) rotation);
        selectLast((EnumSetting<?>) setting("order"));
        assertEquals(List.of("FastPlace", "AutoMLG [None]"), labels());

        ((BooleanSetting) setting("show-modes")).set(false);
        assertEquals(List.of("AutoMLG", "FastPlace"), labels());
        widget.reset();
        assertEquals(List.of("AutoMLG [None]", "FastPlace"), labels());
    }

    @Test
    void showsTheCurrentDelayInPlaceOfBacktracksTargetMode() {
        final Backtrack backtrack = modules.find(Backtrack.class).orElseThrow();
        modules.setEnabled(backtrack, true);
        final IntSetting delay = (IntSetting) backtrack.groups().getFirst().settings().stream()
                .filter(setting -> setting.id().equals("delay")).findFirst().orElseThrow();
        delay.set(250);
        assertEquals(List.of("Backtrack [250ms]"), labels());
        delay.set(350);
        assertEquals(List.of("Backtrack [350ms]"), labels());
        ((BooleanSetting) setting("show-modes")).set(false);
        assertEquals(List.of("Backtrack"), labels());
    }

    @Test
    void alwaysHidesClientAndFiltersRenderClonesByTheirOriginalCategory() {
        modules.setEnabled(modules.find("hud").orElseThrow(), true);
        final Module animations = modules.find(Animations.class).orElseThrow();
        modules.setEnabled(animations, true);
        assertTrue(labels().isEmpty());

        final Module clone = modules.createClone(animations);
        modules.addClone(clone);
        modules.setEnabled(clone, true);
        assertTrue(labels().isEmpty());
        ((BooleanSetting) setting("hide-render-modules")).set(false);
        assertEquals(List.of("Animations #1 [1.7]"), labels());
    }

    private List<String> labels() {
        return list.rows(modules.modules(), false, false).stream().map(row -> row.name + row.suffix).toList();
    }

    private Setting<?> setting(String id) {
        return widget.settings().stream().filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    private static <E extends Enum<E>> void selectLast(EnumSetting<E> setting) {
        setting.set(setting.choices().getLast());
    }
}
