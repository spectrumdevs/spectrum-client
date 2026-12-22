/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.minihud;

import best.spectrum.client.compat.HudIntegrations;
import best.spectrum.client.compat.minihud.MiniHudWidget.RowKey;
import fi.dy.masa.malilib.config.HudAlignment;
import fi.dy.masa.minihud.config.InfoToggle;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class MiniHudCapture {
    private final Map<Object, RowKey> rowKeys = new IdentityHashMap<>();
    private List<RowKey> sortedKeys = List.of();
    private InfoToggle lineType;
    private int lineOrdinal;
    private boolean ownsText;
    private boolean canCapture;
    private boolean refresh;

    public void begin(Minecraft minecraft) {
        final boolean adopted = HudIntegrations.adopted("minihud");
        canCapture = adopted && minecraft.isGameLoadFinished()
                && minecraft.level != null && minecraft.player != null && minecraft.getCameraEntity() != null;
        if (ownsText == adopted) return;

        ownsText = adopted;
        refresh = adopted;
        rowKeys.clear();
        sortedKeys = List.of();
        lineType = null;
    }

    public boolean ownsText() {
        return ownsText;
    }

    public boolean canCapture() {
        return canCapture;
    }

    public long lastUpdate(long original) {
        // Request fresh row identities on adoption without overwriting MiniHUD's cache timestamp.
        return refresh ? original - 50_000_000L : original;
    }

    public void startRows() {
        refresh = false;
        rowKeys.clear();
    }

    public void startLine(InfoToggle type) {
        if (!ownsText) return;
        lineType = type;
        lineOrdinal = 0;
    }

    public void trackRow(List<?> wrappers) {
        if (lineType != null && !wrappers.isEmpty()) {
            rowKeys.put(wrappers.getLast(), new RowKey(lineType, lineOrdinal++));
        }
    }

    public void finishRows(List<?> wrappers) {
        lineType = null;
        if (!ownsText) return;

        // MiniHUD sorts the same wrapper objects by native string width.
        final List<RowKey> keys = new ArrayList<>(wrappers.size());
        for (int i = 0; i < wrappers.size(); i++) {
            final RowKey key = rowKeys.get(wrappers.get(i));
            keys.add(key != null ? key : new RowKey("untyped", i));
        }
        sortedKeys = List.copyOf(keys);
        rowKeys.clear();
    }

    public void capture(List<String> lines, int color, int background, HudAlignment alignment,
                        boolean useBackground, boolean shadow, int lineHeight) {
        if (canCapture && HudIntegrations.content("minihud") instanceof MiniHudWidget widget) {
            widget.capture(lines, sortedKeys, color, background, alignment, useBackground, shadow, lineHeight);
        }
    }
}
