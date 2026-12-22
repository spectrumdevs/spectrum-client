/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.component.SettingControl;
import best.spectrum.client.ui.hud.HudLayout;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.joml.Matrix3x2fStack;

import java.util.List;

import static com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_H;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_SPACE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_UP;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

final class HudEditor {
    final DropdownPanel panel;
    private final HUD hud;
    private final HudLayout layout;
    private final List<WidgetRow> rows;
    private final Object panelVisibility = new Object();
    private HudWidget selected;
    private GuiViewport viewport;
    private float toHud;
    private Drag drag;
    private boolean moved;
    private boolean changingCorner;

    HudEditor(HUD hud, ClickGuiState state) {
        this.hud = hud;
        layout = hud.layout();
        selected = layout.widgets().getFirst();
        rows = layout.widgets().stream()
                .map(widget -> new WidgetRow(widget, layout, state, () -> reset(widget))).toList();
        panel = new DropdownPanel("Widgets", state.widgetsPanel(), rows);
        syncRows();
    }

    void layout(GuiViewport view, SettingControl.Context context) {
        viewport = hud.viewport(Minecraft.getInstance().getWindow());
        toHud = view.pixelScale() / viewport.pixelScale();
        panel.place(view, view.width(), view.height());
        panel.layout(view, 0, context);
    }

    boolean previewing() {
        return InputConstants.isKeyDown(KEY_H);
    }

    void draw(GuiCanvas canvas, SettingControl.Context context, float mouseX, float mouseY, float alpha,
              boolean drawHud, Object keyboardFocus) {
        final AnimationManager animations = context.animations();
        final boolean preview = previewing();
        final float controls = animations.animate(this, !preview, Motion.STANDARD) * alpha;
        final boolean menu = Minecraft.getInstance().level == null;
        canvas.opacity(controls);
        if (menu) {
            canvas.backdrop(0, 0, canvas.width(), canvas.height());
        }
        canvas.rect(0, 0, canvas.width(), canvas.height(), menu ? 0x9c041627 : 0x5004172b);
        if (changingCorner && !preview) {
            highlightRegion(canvas, selected.placement().region());
        }

        // Draw in the gameplay viewport, even if the category board is zoomed in or out.
        final Matrix3x2fStack pose = canvas.graphics().pose();
        pose.pushMatrix();
        try {
            pose.identity();
            final GuiCanvas widgets = GuiCanvas.hud(canvas.graphics(), viewport, 1);
            final boolean freeDrag = moved && selected.placement().region() == Region.FREE;
            hud.draw(widgets, true, drawHud ? 1 : alpha, freeDrag ? selected : null);
            if (!preview) {
                final HudWidget hovered = panel.bounds().contains(mouseX, mouseY) ? null
                        : widgetAt(mouseX * toHud, mouseY * toHud);
                for (final HudWidget widget : layout.widgets()) {
                    if (!widget.active()) continue;
                    final boolean active = widget == selected;
                    final float focus = animations.animate(widget, active || widget == hovered, Motion.STANDARD);
                    widgets.opacity(controls * (.38f + .62f * focus));
                    final float stroke = active ? widgets.pixel() * 2 : widgets.pixel();
                    widgets.outline(widget.x() - stroke, widget.y() - stroke,
                            widget.width() + 2 * stroke, widget.height() + 2 * stroke,
                            0, stroke, active ? 0xffb3e1ff : 0xffe6f4ff);
                }
            }
        } finally {
            pose.popMatrix();
        }
        final float visibility = animations.animate(panelVisibility, !moved, Motion.STANDARD);
        if (controls * visibility > 0) {
            canvas.graphics().nextStratum();
            canvas.opacity(controls * visibility);
            panel.draw(canvas, context, panel.rowAt(mouseX, mouseY), panel.controlAt(mouseX, mouseY),
                    mouseX, mouseY, keyboardFocus, false);
        }
        canvas.opacity(alpha);
    }

    private static void highlightRegion(GuiCanvas canvas, Region region) {
        final float w = canvas.width() / 2;
        final float h = canvas.height() / 2;
        final float x = region.right ? w : 0;
        final float y = region.bottom ? h : 0;
        canvas.rect(x, y, w, h, 0x222e99e9);
        canvas.outline(x, y, w, h, 0, 2 * canvas.pixel(), DropdownPanel.FRAME_COLOR);
    }

    void commit(WidgetRow row, Setting<?> setting) {
        selected = row.widget;
        if (setting == row.region) {
            if (row.region.get() == Region.FREE) {
                move(selected.x(), selected.y());
            } else {
                selected.place(selected.placement().tiled(row.region.get()));
            }
        } else if (setting == row.flow) {
            selected.place(selected.placement().withFlow(row.flow.get()));
        }
        syncRows();
    }

    private void reset(HudWidget widget) {
        selected = widget;
        layout.reset(widget);
        syncRows();
    }

    private void syncRows() {
        rows.forEach(WidgetRow::sync);
    }

    void select(WidgetRow row) {
        selected = row.widget;
    }

    void toggle(HudWidget widget) {
        selected = widget;
        widget.place(widget.placement().toggled());
    }

    void mousePressed(float x, float y, int button) {
        if (drag != null || button != MOUSE_BUTTON_LEFT && button != MOUSE_BUTTON_RIGHT) return;
        x *= toHud;
        y *= toHud;
        final HudWidget hit = widgetAt(x, y);
        if (hit == null) return;
        selected = hit;
        if (button == MOUSE_BUTTON_RIGHT) {
            toggle(hit);
        } else if (hit.isCentered()) {
            openSettings();
        } else {
            drag = new Drag(x, y, x - hit.x(), y - hit.y(), hit.placement(), layout.beginReorder(hit));
        }
    }

    private HudWidget widgetAt(float x, float y) {
        if (selected.placement().region() == Region.FREE && selected.contains(x, y)) return selected;
        return layout.widgetAt(x, y);
    }

    void updateDrag(float x, float y, int modifiers) {
        if (drag == null) return;
        if (selected.isCentered()) {
            cancelDrag();
            return;
        }
        x *= toHud;
        y *= toHud;
        if (!moved && drag.withinThreshold(x, y)) return;
        moved = true;
        changingCorner = drag.reorder() != null && (modifiers & InputConstants.MOD_SHIFT) != 0;
        if (drag.reorder() == null) {
            move(x - drag.offsetX(), y - drag.offsetY());
        } else if (changingCorner) {
            drag.reorder().cancel();
            final Region region = Region.corner(x >= viewport.width() / 2, y >= viewport.height() / 2);
            selected.place(drag.original().tiled(region));
        } else {
            if (selected.placement().region() != drag.original().region()) {
                selected.place(drag.original());
            }
            drag.reorder().move(x, y);
        }
    }

    void mouseReleased(float x, float y) {
        if (drag == null) return;
        x *= toHud;
        y *= toHud;
        if (!moved && drag.withinThreshold(x, y) && selected.contains(x, y)) {
            openSettings();
        }
        finishDrag();
    }

    private void openSettings() {
        rows.stream().filter(row -> row.widget == selected).findFirst().ifPresent(panel::openSettings);
    }

    private void finishDrag() {
        // Keep the previewed placement even when Shift and the mouse are released together.
        if (moved) {
            syncRows();
        }
        drag = null;
        moved = false;
        changingCorner = false;
    }

    boolean isDragging() {
        return drag != null;
    }

    void cancelDrag() {
        if (drag != null) {
            if (drag.reorder() != null) {
                drag.reorder().cancel();
            }
            selected.place(drag.original());
            finishDrag();
        }
    }

    void keyPressed(KeyEvent event) {
        if (drag != null) return;
        final int key = event.key();
        if (key == KEY_SPACE && !event.repeat()) {
            toggle(selected);
        } else if (selected.placement().visible() && !selected.isCentered()) {
            final int dx = (key == KEY_RIGHT ? 1 : 0) - (key == KEY_LEFT ? 1 : 0);
            final int dy = (key == KEY_DOWN ? 1 : 0) - (key == KEY_UP ? 1 : 0);
            if (dx == 0 && dy == 0) return;
            final Placement p = selected.placement();
            if (p.region() == Region.FREE) {
                move(p.x() * (viewport.width() - selected.width()) + dx * viewport.pixel(),
                        p.y() * (viewport.height() - selected.height()) + dy * viewport.pixel());
            } else {
                layout.reorder(selected, dx, dy);
                syncRows();
            }
        }
    }

    private void move(float x, float y) {
        selected.place(new Placement(selected.placement().visible(), Region.FREE, selected.placement().flow(),
                Math.clamp(x / Math.max(1, viewport.width() - selected.width()), 0, 1),
                Math.clamp(y / Math.max(1, viewport.height() - selected.height()), 0, 1)));
    }

    private record Drag(float x, float y, float offsetX, float offsetY, Placement original, HudLayout.Reorder reorder) {
        boolean withinThreshold(float px, float py) {
            return Math.abs(px - x) + Math.abs(py - y) < 4;
        }
    }
}
