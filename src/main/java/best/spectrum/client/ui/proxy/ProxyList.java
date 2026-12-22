/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.proxy;

import best.spectrum.client.proxy.SavedProxy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

final class ProxyList extends ObjectSelectionList<ProxyList.Row> {
    private final ProxyManagerScreen screen;

    ProxyList(ProxyManagerScreen screen, int width, int height) {
        super(Minecraft.getInstance(), width, height, 50, 32);
        this.screen = screen;
    }

    void populate(String selectedName) {
        Row selected = null;
        for (final SavedProxy proxy : screen.manager.proxies()) {
            final Row row = new Row(proxy);
            addEntry(row);
            if (proxy.name().equals(selectedName)) {
                selected = row;
            }
        }
        setSelected(selected == null && !children().isEmpty() ? children().getFirst() : selected);
        if (getSelected() != null) {
            scrollToEntry(getSelected());
        }
    }

    @Override
    public int getRowWidth() {
        return Math.min(308, getWidth() - 32);
    }

    SavedProxy selected() {
        return getSelected() == null ? null : getSelected().proxy;
    }

    @Override
    public void setSelected(Row row) {
        super.setSelected(row);
        screen.select(selected());
    }

    final class Row extends ObjectSelectionList.Entry<Row> {
        private final SavedProxy proxy;
        private final boolean active;
        private final String detail;

        Row(SavedProxy proxy) {
            this.proxy = proxy;
            active = proxy == screen.manager.active();
            final String protocol = proxy.lastKnownType() == SavedProxy.Type.AUTO ? "Auto" : proxy.lastKnownType().name();
            detail = protocol + (proxy.sticky() ? " · Sticky" : "") + " · " + proxy.address();
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
            final int x = getContentX() + 3;
            final int y = getContentYMiddle() - 10;
            final int available = getContentRight() - x - 3;
            graphics.text(minecraft.font, minecraft.font.plainSubstrByWidth(proxy.name(), available - (active ? 48 : 0)),
                    x, y, -1);
            if (active) {
                graphics.text(minecraft.font, "Active", getContentRight() - minecraft.font.width("Active") - 3,
                        y, ProxyScreen.GREEN);
            }
            graphics.text(minecraft.font, minecraft.font.plainSubstrByWidth(detail, available), x, y + 12, ProxyScreen.GRAY);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (!event.isLeftMouse()) return false;
            if (doubleClick && getSelected() == this) {
                screen.activate();
            }
            return super.mouseClicked(event, doubleClick);
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (!event.isSelection()) return super.keyPressed(event);
            screen.activate();
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.literal(proxy.name() + (active ? ", active" : "") + ", " + detail);
        }
    }
}
