/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.setting.Setting;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public record ClickGuiState(
        Map<ModuleCategory, Panel> panels,
        List<ModuleCategory> stack,
        Set<String> expandedModules,
        Set<String> foldedGroups,
        Set<String> expandedEditors,
        Map<String, ChoiceList> choices,
        double horizontalScroll,
        boolean searchOpen,
        String query,
        Panel widgetsPanel
) {
    public static final ClickGuiState DEFAULT = new ClickGuiState(Map.of(), List.of(ModuleCategory.values()),
            Set.of(), Set.of(), Set.of(), Map.of(), 0, false, "", Panel.DEFAULT);
    static final double MAX_COORDINATE = 1_000_000;

    public ClickGuiState {
        panels = Map.copyOf(panels);
        final LinkedHashSet<ModuleCategory> ordered = new LinkedHashSet<>(List.copyOf(stack));
        ordered.addAll(List.of(ModuleCategory.values()));
        stack = List.copyOf(ordered);
        expandedModules = Set.copyOf(expandedModules);
        foldedGroups = Set.copyOf(foldedGroups);
        expandedEditors = Set.copyOf(expandedEditors);
        choices = Map.copyOf(choices);
        horizontalScroll = requireScroll(horizontalScroll);
        Objects.requireNonNull(query);
        Objects.requireNonNull(widgetsPanel);
    }

    public static String editorId(String rowId, Setting<?> setting) {
        return rowId + "/" + setting.id();
    }

    public Panel panel(ModuleCategory category) {
        return panels.getOrDefault(category, Panel.DEFAULT);
    }

    public ChoiceList choiceList(String editorId) {
        return choices.getOrDefault(editorId, ChoiceList.DEFAULT);
    }

    private static double requireCoordinate(double value, double minimum) {
        if (!Double.isFinite(value) || value < minimum || value > MAX_COORDINATE) {
            throw new IllegalArgumentException("Invalid ClickGUI coordinate: " + value);
        }
        return value;
    }

    private static double requireScroll(double value) {
        return requireCoordinate(value, 0);
    }

    public record Position(double x, double y) {
        public Position {
            x = requireCoordinate(x, -MAX_COORDINATE);
            y = requireCoordinate(y, -MAX_COORDINATE);
        }
    }

    public record Panel(Position position, boolean folded, double scroll, double unfilteredScroll) {
        public static final Panel DEFAULT = new Panel(null, false, 0, 0);

        public Panel {
            scroll = requireScroll(scroll);
            unfilteredScroll = requireScroll(unfilteredScroll);
        }
    }

    public record ChoiceList(String filter, double scroll) {
        public static final ChoiceList DEFAULT = new ChoiceList("", 0);

        public ChoiceList {
            Objects.requireNonNull(filter);
            scroll = requireScroll(scroll);
        }
    }
}
