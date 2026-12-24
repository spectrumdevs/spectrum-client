/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.component.Dropdown;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget.Size;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ModuleListWidget implements HudWidget.Painter {
    private enum Order {
        LONGEST_TO_SHORTEST, SHORTEST_TO_LONGEST;

        @Override
        public String toString() {
            return this == LONGEST_TO_SHORTEST ? "Longest" : "Shortest";
        }
    }

    private static final Comparator<Row> SHORTEST_FIRST = Comparator.comparingDouble(row -> row.width);
    private static final Comparator<Row> LONGEST_FIRST = SHORTEST_FIRST.reversed();
    private final EnumSetting<Order> order = EnumSetting.builder("order", Order.class)
            .displayName("Order By")
            .description("Sort from longest to shortest or shortest to longest, including visible modes.")
            .defaultValue(Order.LONGEST_TO_SHORTEST).build();
    private final BooleanSetting showModes = BooleanSetting.builder("show-modes")
            .defaultValue(true).description("Show each module's mode or status after its name.").build();
    private final BooleanSetting hideRender = BooleanSetting.builder("hide-render-modules")
            .defaultValue(true).description("Hide modules from the Render category.").build();
    private final HudWidget widget = HudWidget.builder("module-list", "Module List").at(Region.TOP_RIGHT).draw(this);
    private final Row placeholder = new Row(widget.name());
    private final AnimationManager animations = new AnimationManager();
    private final Map<Module, Row> visible = new IdentityHashMap<>();
    private final List<Row> rows = new ArrayList<>();

    public HudWidget widget() {
        return widget;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(order, showModes, hideRender);
    }

    @Override
    public boolean prepare(boolean preview, boolean animate) {
        return !rows(ModuleManager.getInstance().modules(), preview, animate).isEmpty();
    }

    List<Row> rows(List<Module> modules, boolean preview, boolean animate) {
        animations.beginFrame(animate);
        rows.clear();
        for (final Module module : modules) {
            if (!module.isEnabled()) continue;
            final ModuleCategory category = module.original().category();
            if (category == ModuleCategory.CLIENT || (category == ModuleCategory.RENDER && hideRender.get())) continue;

            final Row row = visible.computeIfAbsent(module, key -> new Row(key.name()));
            row.measure(showModes.get() ? module : null);
            rows.add(row);
        }
        if (visible.size() != rows.size()) {
            visible.values().removeIf(row -> {
                if (rows.contains(row)) return false;
                animations.remove(row);
                animations.remove(row.slide);
                return true;
            });
        }
        if (rows.isEmpty() && preview) {
            placeholder.measure(null);
            rows.add(placeholder);
            return rows;
        }
        rows.sort(order.get() == Order.LONGEST_TO_SHORTEST ? LONGEST_FIRST : SHORTEST_FIRST);
        for (int i = 0; i < rows.size(); i++) {
            final Row row = rows.get(i);
            // Match the widget's resize curve so the rows below always fit while the gap opens.
            row.position = animations.animate(row, (float) i, Motion.REVEAL);
            row.progress = animations.animate(row.slide, true, Motion.SLIDE, 0);
        }
        return rows;
    }

    private static Enum<?> firstMode(Module module) {
        for (final SettingGroup group : module.groups()) {
            for (final Setting<?> setting : group.settings()) {
                if (setting instanceof EnumSetting<?> mode) return mode.get();
            }
        }
        return null;
    }

    @Override
    public Size measure() {
        final float width = Math.max(rows.getFirst().width, rows.getLast().width);
        return new Size(width, rows.size() * HudText.height());
    }

    boolean alignsRight() {
        final Placement placement = widget.placement();
        return placement.region() == Region.FREE ? placement.x() >= .5f : placement.region().column != 0;
    }

    @Override
    @SuppressWarnings("try")
    public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
        final float lineHeight = HudText.height();
        final float baseline = FontRenderer.baseline(HudText.SIZE, HudText.WEIGHT, lineHeight);
        final boolean right = alignsRight();
        // Use the animated width so right-aligned rows stay anchored as a longer row enters.
        final float edge = right ? x + widget.localWidth() : x;
        for (final Row row : rows) {
            if (row.progress == 0) continue;
            final float rowBaseline = y + row.top(lineHeight) + baseline;
            if (row.progress < 1) {
                try (GuiCanvas.Clip ignored = canvas.clip(x, y, widget.localWidth(), height)) {
                    row.draw(canvas, edge, right, rowBaseline);
                }
            } else {
                row.draw(canvas, edge, right, rowBaseline);
            }
        }
    }

    static final class Row {
        final String name;
        private final Object slide = new Object();
        private Enum<?> mode;
        private @Nullable String status;
        private int fontRevision = -1;
        String suffix;
        private float nameWidth;
        private float width;
        private float position;
        private float progress = 1;

        private Row(String name) {
            this.name = name;
        }

        private void measure(@Nullable Module module) {
            final String status = module == null ? null : module.hudSuffix();
            final Enum<?> mode = module == null || status != null ? null : firstMode(module);
            if (this.mode == mode && Objects.equals(this.status, status)
                    && fontRevision == FontRenderer.revision()) return;

            this.mode = mode;
            this.status = status;
            fontRevision = FontRenderer.revision();
            final String label = mode == null ? status : Dropdown.enumLabel(mode);
            suffix = label == null ? "" : " [" + label + "]";
            nameWidth = FontRenderer.width(name, HudText.SIZE, HudText.WEIGHT);
            width = nameWidth + FontRenderer.width(suffix, HudText.SIZE, HudText.WEIGHT);
        }

        float left(boolean right) {
            return right ? -width * progress : width * (progress - 1);
        }

        float top(float lineHeight) {
            return position * lineHeight;
        }

        private void draw(GuiCanvas canvas, float edge, boolean right, float baseline) {
            final float left = edge + left(right);
            final float opacity = Math.min(1, progress * 3);
            canvas.text(name, left, baseline, HudText.SIZE, HudText.WEIGHT, ARGB.white(opacity));
            if (!suffix.isEmpty()) {
                canvas.text(suffix, left + nameWidth, baseline, HudText.SIZE, HudText.WEIGHT,
                        ARGB.color(opacity, HudText.LABEL));
            }
        }
    }
}
