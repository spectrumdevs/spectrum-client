/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.util.render.GuiViewport;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class CategoryPanel extends DropdownPanel {
    static final Comparator<Module> MODULE_ORDER = Comparator.comparing((Module m) -> m.original().name(),
            String.CASE_INSENSITIVE_ORDER).thenComparingInt(Module::cloneNumber);
    final ModuleCategory category;

    CategoryPanel(ModuleCategory category, List<Module> modules, ClickGuiState state) {
        super(title(category), state.panel(category), List.of());
        this.category = category;
        rows = modules.stream().sorted(MODULE_ORDER)
                .<Row>map(module -> new ModuleRow(module, state)).toList();
        filteredRows = rows;
    }

    private static String title(ModuleCategory category) {
        final String id = category.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    @Override
    float defaultLeft(GuiViewport view, float width) {
        return view.snap(MARGIN) + category.ordinal() * (width + view.snap(GAP));
    }

    @Override
    float defaultTop(GuiViewport view) {
        return view.snap(MARGIN);
    }

    static final class ModuleRow extends Row {
        final Module module;
        private Keybind lastBind;
        private String bindLabel = "";

        private ModuleRow(Module module, ClickGuiState state) {
            super(module.id(), module.name(), module.description(), module.groups(), state);
            this.module = module;
        }

        @Override
        boolean isEnabled() {
            return module.isEnabled();
        }

        @Override
        boolean isToggleable() {
            return module.isToggleable();
        }

        @Override
        String bindLabel() {
            if (!module.isToggleable()) {
                return "";
            }
            final Keybind bind = module.keybind();
            if (!bind.equals(lastBind)) {
                lastBind = bind;
                bindLabel = bind.isBound() ? bind.label() : "";
            }
            return bindLabel;
        }
    }
}
