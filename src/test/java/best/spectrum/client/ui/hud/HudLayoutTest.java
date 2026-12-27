/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudLayout.Region;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HudLayoutTest {
    @Test
    void centersRowsAndStartsTheStackPastTheTallestTile() {
        final HudWidget anchor = tile("anchor", Region.TOP_CENTER, 60, 20);
        final HudWidget row = tile("row", Region.TOP_CENTER, 30, 40);
        final HudWidget stack = tile("stack", Region.TOP_CENTER, 40, 10);
        final HudLayout layout = new HudLayout(List.of(anchor, row, stack));
        row.place(row.placement().withFlow(Flow.ROW));

        layout.arrange(200, 150, false, false, null, 10, 4, 23);
        assertEquals(53, anchor.insetX());
        assertEquals(117, row.insetX());
        assertEquals(10, row.insetY());
        assertEquals(80, stack.insetX());
        assertEquals(54, stack.insetY());
        assertEquals(68, layout.topCenterInset());

        layout.arrange(100, 150, false, false, null, 10, 4, 23);
        assertEquals(20, anchor.insetX());
        assertEquals(35, row.insetX());
        assertEquals(34, row.insetY());
        assertEquals(78, stack.insetY());
        assertEquals(92, layout.topCenterInset());
    }

    @Test
    void onlyReservesBossBarSpaceForVisibleTopCenterTiles() {
        final HudWidget center = tile("center", Region.TOP_CENTER, 60, 20);
        final HudWidget corner = tile("corner", Region.TOP_LEFT, 50, 60);
        final HudLayout layout = new HudLayout(List.of(center, corner));
        layout.arrange(200, 150, false, false, null, 10, 4, 23);
        assertEquals(34, layout.topCenterInset());

        center.place(center.placement().toggled());
        assertEquals(0, layout.topCenterInset());
        center.place(center.placement().toggled().tiled(Region.FREE));
        assertEquals(0, layout.topCenterInset());
    }

    @Test
    void reordersUnevenBottomTilesFromTheBottomEdge() {
        final HudWidget anchor = tile("anchor", Region.BOTTOM_CENTER, 60, 20);
        final HudWidget second = tile("second", Region.BOTTOM_CENTER, 30, 40);
        final HudWidget third = tile("third", Region.BOTTOM_CENTER, 40, 10);
        final HudLayout layout = new HudLayout(List.of(anchor, second, third));
        layout.arrange(200, 150, false, false, null, 10, 4, 23);
        assertEquals(70, anchor.insetX());
        assertEquals(33, anchor.insetY());
        assertEquals(85, second.insetX());
        assertEquals(57, second.insetY());
        assertEquals(101, third.insetY());

        final HudLayout.Reorder drag = layout.beginReorder(third);
        drag.move(100, 79);
        assertEquals(List.of("anchor", "third", "second"), layout.order());
        drag.cancel();
        layout.reorder(anchor, 0, -1);
        assertEquals(List.of("second", "anchor", "third"), layout.order());
    }

    @Test
    void wrapsAndReordersColumnsOnShortScreens() {
        final HudWidget anchor = tile("anchor", Region.TOP_CENTER, 60, 20);
        final HudWidget first = tile("first", Region.TOP_CENTER, 40, 35);
        final HudWidget second = tile("second", Region.TOP_CENTER, 30, 40);
        final HudLayout layout = new HudLayout(List.of(anchor, first, second));
        layout.arrange(200, 90, false, false, null, 10, 4, 0);
        assertEquals(58, first.insetX());
        assertEquals(107, second.insetX());
        assertEquals(34, first.insetY());
        assertEquals(34, second.insetY());
        assertEquals(78, layout.topCenterInset());

        final HudLayout.Reorder drag = layout.beginReorder(second);
        drag.move(80, 46);
        assertEquals(List.of("anchor", "second", "first"), layout.order());
    }

    private static HudWidget tile(String id, Region region, float width, float height) {
        return HudWidget.builder(id, id).at(region).size(width, height).draw((canvas, x, y, w, h) -> {});
    }
}
