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
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.component.ActionButton;
import best.spectrum.client.ui.component.KeybindControl;
import best.spectrum.client.util.render.GuiViewport;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class CategoryPanel extends DropdownPanel {
    static final Comparator<Module> MODULE_ORDER = Comparator.comparing((Module m) -> m.original().name(),
            String.CASE_INSENSITIVE_ORDER).thenComparingInt(Module::cloneNumber);
    final ModuleCategory category;

    CategoryPanel(ModuleCategory category, List<Module> modules, ClickGuiState state, Consumer<Module> remove) {
        super(title(category), state.panel(category), List.of());
        this.category = category;
        setModules(modules, state, remove);
    }

    void setModules(List<Module> modules, ClickGuiState state, Consumer<Module> remove) {
        rows = modules.stream().sorted(MODULE_ORDER)
                .<Row>map(module -> new ModuleRow(module, state, remove)).toList();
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
        return PanelSwitcher.bounds(view).bottom() + view.snap(MARGIN);
    }

    static final class ModuleRow extends Row {
        final Module module;
        final @Nullable KeybindControl keybind;
        private Keybind lastBind;
        private String bindLabel = "";

        private ModuleRow(Module module, ClickGuiState state, Consumer<Module> remove) {
            super(module.id(), module.name(), module.description(), groupsFor(module), state);
            this.module = module;
            keybind = module.isToggleable() ? (KeybindControl) controlFor(module.keybindSetting()) : null;
            if (module.isClone()) {
                addAction(new ActionButton("Remove Clone", "Confirm Removal", () -> remove.accept(module)));
            }
        }

        private static List<SettingGroup> groupsFor(Module module) {
            if (!module.isToggleable()) return module.groups();

            final List<SettingGroup> groups = new ArrayList<>(module.groups());
            groups.add(SettingGroup.builder("keybind")
                    .add(module.keybindSetting()).add(module.keybindModeSetting()).build());
            if (module.isClone()) {
                groups.add(SettingGroup.builder("clone").build());
            }
            return groups;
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
            if (keybind == null) return "";
            if (keybind.isCapturing()) return "[Press a key]";
            final Keybind bind = module.keybind();
            if (!bind.equals(lastBind)) {
                lastBind = bind;
                bindLabel = bind.isBound() ? bind.label() : "";
            }
            return bindLabel;
        }
    }
}
