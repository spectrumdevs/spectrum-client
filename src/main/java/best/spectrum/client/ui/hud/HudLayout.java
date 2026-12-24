/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.render.GuiCanvas;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class HudLayout {
    public enum Region {
        FREE(0, false),
        TOP_LEFT(0, false),
        TOP_CENTER(1, false),
        TOP_RIGHT(2, false),
        BOTTOM_LEFT(0, true),
        BOTTOM_CENTER(1, true),
        BOTTOM_RIGHT(2, true);

        public final int column;
        public final boolean right;
        public final boolean bottom;

        Region(int column, boolean bottom) {
            this.column = column;
            this.right = column == 2;
            this.bottom = bottom;
        }

        boolean centered() {
            return column == 1;
        }

        public static Region at(float relativeX, boolean bottom) {
            if (relativeX < 1f / 3) return bottom ? BOTTOM_LEFT : TOP_LEFT;
            if (relativeX < 2f / 3) return bottom ? BOTTOM_CENTER : TOP_CENTER;
            return bottom ? BOTTOM_RIGHT : TOP_RIGHT;
        }
    }

    public enum Flow {
        ROW, COLUMN
    }

    /** Free positions are fractions of the available travel, so edges survive resizing. */
    public record Placement(boolean visible, Region region, Flow flow, float x, float y) {
        public Placement {
            if (region == null || flow == null || !(x >= 0 && x <= 1 && y >= 0 && y <= 1)) {
                throw new IllegalArgumentException("Invalid HUD placement");
            }
        }

        public Placement toggled() {
            return new Placement(!visible, region, flow, x, y);
        }

        public Placement tiled(Region region) {
            return new Placement(visible, region, flow, x, y);
        }

        public Placement withFlow(Flow flow) {
            return new Placement(visible, region, flow, x, y);
        }
    }

    private static final List<Region> TILED_REGIONS = List.of(Region.TOP_LEFT, Region.TOP_CENTER, Region.TOP_RIGHT,
            Region.BOTTOM_LEFT, Region.BOTTOM_CENTER, Region.BOTTOM_RIGHT);
    private final List<HudWidget> widgets;
    private final List<HudWidget> order = new ArrayList<>();
    private final List<HudWidget> drawOrder = new ArrayList<>();
    private final List<HudWidget> rowTiles = new ArrayList<>();
    private final List<HudWidget> stackTiles = new ArrayList<>();
    private final AnimationManager animations = new AnimationManager();
    private float canvasWidth;
    private float canvasHeight;
    private float margin;
    private float padding;
    private float hotbarHeight;
    private float stackLeft;
    private float stackWidth;

    public HudLayout(List<HudWidget> widgets) {
        this.widgets = List.copyOf(widgets);
        reset();
    }

    public List<HudWidget> widgets() {
        return widgets;
    }

    public float topCenterInset() {
        float bottom = 0;
        for (final HudWidget widget : widgets) {
            if (widget.placement().region() != Region.TOP_CENTER || !widget.tiled()) continue;
            // Reserve the destination immediately and keep the old space while a tile slides up.
            bottom = Math.max(bottom, Math.max(widget.insetY() + widget.targetHeight(), widget.y() + widget.height()));
        }
        return bottom > 0 ? bottom + padding : 0;
    }

    public HudWidget widgetAt(float x, float y) {
        for (int i = drawOrder.size() - 1; i >= 0; i--) {
            final HudWidget widget = drawOrder.get(i);
            if (widget.contains(x, y)) return widget;
        }
        return null;
    }

    public List<String> order() {
        return order.stream().map(HudWidget::id).toList();
    }

    public void restoreOrder(List<String> ids) {
        order.clear();
        for (final String id : ids) {
            for (final HudWidget widget : widgets) {
                if (widget.id().equals(id)) {
                    order.add(widget);
                    break;
                }
            }
        }
        // New widgets join their default predecessor without disturbing a saved custom order.
        int next = 0;
        for (final HudWidget widget : widgets) {
            final int index = order.indexOf(widget);
            if (index < 0) {
                order.add(next++, widget);
            } else {
                next = index + 1;
            }
        }
    }

    public HudWidget anchor(Region region) {
        if (region == Region.FREE) return null;
        for (final HudWidget widget : order) {
            final Placement placement = widget.placement();
            if (widget.tiled() && placement.region() == region) return widget;
        }
        return null;
    }

    public void reorder(HudWidget widget, int dx, int dy) {
        final Region region = widget.placement().region();
        if (!widget.tiled()) return;

        final HudWidget anchor = anchor(region);
        final Flow flow = dx != 0 ? Flow.ROW : Flow.COLUMN;
        if (widget != anchor && widget.placement().flow() != flow) return;
        final int step = flow == Flow.ROW ? (region.right ? -dx : dx) : (region.bottom ? -dy : dy);
        final int index = order.indexOf(widget);
        if (step == 0 || index < 0) return;
        for (int i = index + step; i >= 0 && i < order.size(); i += step) {
            final HudWidget other = order.get(i);
            final Placement placement = other.placement();
            if (other.tiled() && placement.region() == region && (other == anchor || placement.flow() == flow)) {
                swap(index, i);
                return;
            }
        }
    }

    private void swap(int a, int b) {
        final HudWidget first = order.get(a);
        final HudWidget second = order.get(b);
        final Placement left = first.placement();
        final Placement right = second.placement();
        // The displaced anchor takes the incoming widget's place in its row or column.
        if (left.flow() != right.flow()) {
            first.place(left.withFlow(right.flow()));
            second.place(right.withFlow(left.flow()));
        }
        Collections.swap(order, a, b);
    }

    public Reorder beginReorder(HudWidget widget) {
        final Placement placement = widget.placement();
        if (!widget.tiled() || !order.contains(widget)) return null;

        return new Reorder(widget, placement.region());
    }

    public void reset() {
        restoreOrder(List.of());
        widgets.forEach(HudWidget::reset);
    }

    public void reset(HudWidget widget) {
        final int index = widgets.indexOf(widget);
        if (index < 0) return;

        widget.reset();
        order.remove(widget);
        order.add(index, widget);
    }

    public void draw(GuiCanvas canvas, boolean preview, boolean animate, float opacity, HudWidget dragged,
                     float margin, float padding, float hotbarHeight, Rectangle playerList) {
        animations.beginFrame(animate);
        arrange(canvas.width(), canvas.height(), preview, animate, dragged, margin, padding, hotbarHeight);
        for (final HudWidget widget : drawOrder) {
            widget.draw(canvas, animations, opacity, widget == dragged, playerList);
        }
        canvas.opacity(opacity);
    }

    void arrange(float width, float height, boolean preview, boolean animate, HudWidget dragged,
                 float margin, float padding, float hotbarHeight) {
        canvasWidth = width;
        canvasHeight = height;
        this.margin = margin;
        this.padding = padding;
        this.hotbarHeight = hotbarHeight;
        drawOrder.clear();
        for (final HudWidget widget : widgets) {
            final Placement placement = widget.placement();
            if (placement.region() != Region.FREE && widget != dragged) {
                drawOrder.add(widget);
            }
            widget.measure(preview, animate);
            if (widget.active() && placement.region() == Region.FREE) {
                widget.target(placement.x() * Math.max(0, canvasWidth - widget.targetWidth()),
                        placement.y() * Math.max(0, canvasHeight - widget.targetHeight()));
            }
        }
        for (final Region region : TILED_REGIONS) {
            tile(region);
        }
        // A newly detached widget must stay above the tile that slides into its old slot.
        for (final HudWidget widget : widgets) {
            if (widget.placement().region() == Region.FREE && widget != dragged) {
                drawOrder.add(widget);
            }
        }
        if (dragged != null) {
            drawOrder.add(dragged);
        }
    }

    private void tile(Region region) {
        final HudWidget anchor = anchor(region);
        if (anchor == null) return;

        // Only the final draw mirrors right and bottom edges.
        anchor.target(margin, margin);
        rowTiles.clear();
        if (region.centered()) {
            rowTiles.add(anchor);
        }
        tile(region, anchor, Flow.ROW);
        if (region.centered()) {
            tileCenter(region, anchor);
        } else {
            tile(region, anchor, Flow.COLUMN);
        }
    }

    private void tileCenter(Region region, HudWidget anchor) {
        final float inset = region.bottom ? hotbarHeight : 0;
        // The last tile in each wrapped row gives its full width, including gaps.
        float line = -1;
        float shift = 0;
        float stackStart = margin;
        for (int i = rowTiles.size() - 1; i >= 0; i--) {
            final HudWidget widget = rowTiles.get(i);
            if (widget.insetY() != line) {
                line = widget.insetY();
                shift = (canvasWidth - margin - widget.insetX() - widget.targetWidth()) / 2;
            }
            widget.target(widget.insetX() + shift, line + inset);
            stackStart = Math.max(stackStart, widget.insetY() + widget.targetHeight() + padding);
        }

        // Wrap into equal-width stacks and center the group beneath the rows.
        stackTiles.clear();
        stackWidth = 0;
        int column = 0;
        float y = stackStart;
        for (final HudWidget widget : order) {
            final Placement placement = widget.placement();
            if (widget == anchor || !widget.tiled() || placement.region() != region || placement.flow() != Flow.COLUMN) {
                continue;
            }
            if (y > stackStart && y + widget.targetHeight() > canvasHeight - margin) {
                column++;
                y = stackStart;
            }
            stackWidth = Math.max(stackWidth, widget.targetWidth());
            widget.target(column, y);
            stackTiles.add(widget);
            y += widget.targetHeight() + padding;
        }
        stackLeft = (canvasWidth - stackWidth - column * (stackWidth + padding)) / 2;
        for (final HudWidget widget : stackTiles) {
            final float x = stackLeft + widget.insetX() * (stackWidth + padding);
            widget.target(x + (stackWidth - widget.targetWidth()) / 2, widget.insetY());
        }
    }

    private void tile(Region region, HudWidget anchor, Flow flow) {
        final boolean row = flow == Flow.ROW;
        final float limit = (row ? canvasWidth : canvasHeight) - margin;
        float offset = margin + (row ? anchor.targetWidth() : anchor.targetHeight()) + padding;
        float line = margin;
        float thickness = row ? anchor.targetHeight() : anchor.targetWidth();
        for (final HudWidget widget : order) {
            final Placement placement = widget.placement();
            if (widget == anchor || !widget.tiled() || placement.region() != region || placement.flow() != flow) {
                continue;
            }

            final float length = row ? widget.targetWidth() : widget.targetHeight();
            if (!row) {
                offset = clearRows(widget, line, offset);
            }
            if (offset > margin && offset + length > limit) {
                line += thickness + padding;
                offset = row ? margin : clearRows(widget, line, margin);
                if (!row && offset + length > limit) {
                    line = nextColumn(widget, line);
                    offset = clearRows(widget, line, margin);
                }
                thickness = 0;
            }
            widget.target(row ? offset : line, row ? line : offset);
            if (row) {
                rowTiles.add(widget);
            }
            offset += length + padding;
            thickness = Math.max(thickness, row ? widget.targetHeight() : widget.targetWidth());
        }
    }

    // A tall row tile and a wide column tile can intersect even before either wraps.
    private float clearRows(HudWidget widget, float x, float y) {
        for (final HudWidget other : rowTiles) {
            if (x + widget.targetWidth() + padding > other.insetX()
                    && x < other.insetX() + other.targetWidth() + padding
                    && y + widget.targetHeight() + padding > other.insetY()) {
                y = Math.max(y, other.insetY() + other.targetHeight() + padding);
            }
        }
        return y;
    }

    // On a short screen a column may have to start beside a row tile instead of below it.
    private float nextColumn(HudWidget widget, float x) {
        float nearest = Float.POSITIVE_INFINITY;
        for (final HudWidget other : rowTiles) {
            final float edge = other.insetX() + other.targetWidth() + padding;
            if (edge <= x || edge >= nearest || edge + widget.targetWidth() > canvasWidth - margin) continue;
            if (clearRows(widget, edge, margin) + widget.targetHeight() <= canvasHeight - margin) {
                nearest = edge;
            }
        }
        return Float.isFinite(nearest) ? nearest : x;
    }

    public final class Reorder {
        private final Region region;
        private final float width = canvasWidth;
        private final float height = canvasHeight;
        private final float halfPadding = padding / 2;
        private final List<Slot> row = new ArrayList<>();
        private final List<Slot> column = new ArrayList<>();
        private final int original;
        private List<Slot> slots;
        private int position;

        private Reorder(HudWidget widget, Region region) {
            this.region = region;
            final HudWidget anchor = anchor(region);
            final List<Slot> branch = widget.placement().flow() == Flow.ROW ? row : column;
            // Keep drop targets fixed while widgets animate, resize or wrap underneath the pointer.
            tile(region);
            float stackX = stackLeft;
            for (int i = 0; i < order.size(); i++) {
                final HudWidget other = order.get(i);
                final Placement placement = other.placement();
                if (!other.tiled() || placement.region() != region) continue;
                if (other == widget) {
                    position = branch.size();
                }
                if (other == anchor || placement.flow() == Flow.ROW) {
                    row.add(new Slot(i, other.insetX(), other.insetY(), other.targetWidth(), other.targetHeight()));
                }
                if (other == anchor || placement.flow() == Flow.COLUMN) {
                    // A centered stack shares a single vertical line even when its tiles have different widths.
                    if (region.centered() && other != anchor && other.insetY() <= column.getLast().offset()) {
                        stackX += stackWidth + padding;
                    }
                    final float line = region.centered() ? stackX : other.insetX();
                    final float thickness = region.centered() ? stackWidth : other.targetWidth();
                    column.add(new Slot(i, other.insetY(), line, other.targetHeight(), thickness));
                }
            }
            slots = branch;
            original = position;
        }

        private static float distance(List<Slot> branch, float main, float cross) {
            float nearest = Float.POSITIVE_INFINITY;
            // Skip the shared anchor. Either branch can wrap across the other axis.
            for (int i = 1; i < branch.size(); i++) {
                final Slot slot = branch.get(i);
                final float dx = main - Math.clamp(main, slot.offset(), slot.offset() + slot.length());
                final float dy = cross - Math.clamp(cross, slot.line(), slot.line() + slot.thickness());
                nearest = Math.min(nearest, dx * dx + dy * dy);
            }
            return nearest;
        }

        public void move(float x, float y) {
            final float insetX = region.right ? width - x : x;
            final float insetY = region.bottom ? height - y : y;
            final float toRow = distance(row, insetX, insetY);
            final float toColumn = distance(column, insetY, insetX);
            if (original == 0) {
                final List<Slot> branch = toRow < toColumn ? row : column;
                if (branch != slots) {
                    cancel();
                    slots = branch;
                }
            } else if (slots == row ? toColumn == 0 : toRow == 0) {
                cancel();
                return;
            }
            final float main = slots == row ? insetX : insetY;
            final float cross = slots == row ? insetY : insetX;
            final float firstLine = slots.getFirst().line();
            final float lastLine = slots.getLast().line();
            if (firstLine != lastLine && cross < firstLine) {
                moveTo(0);
                return;
            }

            float line = firstLine;
            float crossEnd = firstLine;
            for (final Slot slot : slots) {
                if (cross < slot.line() - halfPadding) break;
                line = slot.line();
                crossEnd = Math.max(crossEnd, line + slot.thickness());
            }
            if (firstLine != lastLine && cross > crossEnd && line == lastLine) {
                moveTo(slots.size() - 1);
                return;
            }

            int next = 0;
            for (int i = 0; i < slots.size(); i++) {
                if (i == original) continue;
                final Slot slot = slots.get(i);
                final boolean beforeCenter = i < original ? main <= slot.center() : main < slot.center();
                if (slot.line() > line || slot.line() == line && beforeCenter) break;
                next++;
            }
            moveTo(next);
        }

        public void cancel() {
            moveTo(original);
        }

        private void moveTo(int next) {
            if (next == position) return;

            final int step = next > position ? 1 : -1;
            for (int i = position; i != next; i += step) {
                swap(slots.get(i).index(), slots.get(i + step).index());
            }
            position = next;
        }

        private record Slot(int index, float offset, float line, float length, float thickness) {
            float center() {
                return offset + length / 2;
            }
        }
    }
}
