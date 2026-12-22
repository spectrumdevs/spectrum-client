/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.component.ActionButton;
import best.spectrum.client.ui.hud.HudLayout;
import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget;

import java.util.List;

final class WidgetRow extends DropdownPanel.Row {
    final HudWidget widget;
    final EnumSetting<Region> region;
    final EnumSetting<Flow> flow;

    WidgetRow(HudWidget widget, HudLayout layout, ClickGuiState state, Runnable reset) {
        final EnumSetting<Region> region = EnumSetting.builder("position", Region.class)
                .description("Choose an anchor or Free. Shift-drag a tiled widget to change its anchor.")
                .defaultValue(widget.defaultRegion()).build();
        final EnumSetting<Flow> flow = EnumSetting.builder("tile-flow", Flow.class)
                .description("Row places widgets side by side. Column stacks them down from the top or up from the bottom.")
                .defaultValue(Flow.COLUMN)
                .visibleWhen(() -> region.get() != Region.FREE && layout.anchor(region.get()) != widget).build();
        final SettingGroup.Builder group = SettingGroup.builder("widget").add(region).add(flow);
        widget.settings().forEach(group::add);
        super("widget-" + widget.id(), widget.name(), "", List.of(group.build()), state);
        this.widget = widget;
        this.region = region;
        this.flow = flow;
        addAction(new ActionButton("Reset", reset));
    }

    @Override
    boolean isEnabled() {
        return widget.placement().visible();
    }

    void sync() {
        region.set(widget.placement().region());
        flow.set(widget.placement().flow());
    }
}
