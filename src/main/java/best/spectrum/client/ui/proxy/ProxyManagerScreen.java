/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.proxy;

import best.spectrum.client.config.ProxyManager;
import best.spectrum.client.proxy.ProxyProbe;
import best.spectrum.client.proxy.ProxyRoute;
import best.spectrum.client.proxy.SavedProxy;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public final class ProxyManagerScreen extends ProxyScreen {
    private static final String SAVE_FAILED = "Could not save proxies.json.";
    private final Screen parent;
    private String selectedName;
    private ProxyList list;
    private Button use;
    private Button edit;
    private Button delete;
    private Button refresh;

    public ProxyManagerScreen(Screen parent) {
        super("Proxies");
        this.parent = parent;
        if (manager.active() != null) {
            selectedName = manager.active().name();
        }
    }

    @Override
    protected void init() {
        final int left = width / 2 - 154;
        final int bottom = height - 28;
        if (manager.unavailable()) {
            button(Component.literal("Retry"), left, bottom, 152, () -> {
                manager.load();
                rebuildWidgets();
            });
            button(CommonComponents.GUI_BACK, left + 156, bottom, 152, this::onClose);
            return;
        }

        final ProxyRoute route = manager.route();
        final Button check = button(Component.literal("Check IP"), left + 208, 22, 100,
                () -> runTask("Checking exit IP...", "Could not check the proxy IP.",
                        () -> "Exit IP: " + ProxyProbe.checkIp(route)));
        check.active = route != null;
        check.setTooltip(Tooltip.create(Component.literal("Check the active proxy through api.ipify.org.")));
        list = addRenderableWidget(new ProxyList(this, width, height - 128));
        use = button(Component.literal("Use Proxy"), left, bottom - 24, 100, this::activate);
        refresh = button(Component.literal("Refresh IP"), left + 104, bottom - 24, 100, this::refresh);
        refresh.setTooltip(Tooltip.create(Component.literal("Request a new session for the active sticky proxy.")));
        button(Component.literal("Disable"), left + 208, bottom - 24, 100, () ->
                runTask("Disabling proxy...", SAVE_FAILED, () -> {
                    manager.disable();
                    return "Proxy disabled.";
                })).active = route != null;
        button(Component.literal("Add..."), left, bottom, 74, () -> openEditor(null));
        edit = button(Component.translatable("selectServer.edit"), left + 78, bottom, 74,
                () -> openEditor(list.selected()));
        delete = button(Component.translatable("selectServer.delete"), left + 156, bottom, 74, this::confirmDelete);
        button(CommonComponents.GUI_DONE, left + 234, bottom, 74, this::onClose);
        list.populate(selectedName);
    }

    void select(SavedProxy proxy) {
        selectedName = proxy == null ? null : proxy.name();
        edit.active = delete.active = proxy != null && !busy();
        use.active = edit.active && proxy != manager.active();
        refresh.active = edit.active && proxy == manager.active() && proxy.sticky();
    }

    void activate() {
        final SavedProxy proxy = list.selected();
        if (proxy == null || !use.active) return;
        final ProxyManager.Selection selection = manager.select(proxy, false);
        runTask("Activating proxy...", "Could not activate this proxy.", () -> {
            selection.apply();
            return "Proxy enabled for new connections.";
        });
    }

    private void refresh() {
        final SavedProxy proxy = list.selected();
        final ProxyManager.Selection selection = manager.select(proxy, true);
        runTask("Refreshing session...", SAVE_FAILED, () -> {
            selection.apply();
            return "New session saved. Check IP to see the exit address.";
        });
    }

    private void openEditor(SavedProxy proxy) {
        minecraft.gui.setScreen(new ProxyEditorScreen(this, proxy));
    }

    void saved(String name) {
        selectedName = name;
        status("Proxy saved.", GREEN);
        minecraft.gui.setScreen(this);
    }

    private void confirmDelete() {
        final SavedProxy proxy = list.selected();
        final String detail = proxy == manager.active() ? " New connections will be direct." : "";
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.gui.setScreen(this);
            if (confirmed) {
                runTask("Deleting proxy...", SAVE_FAILED, () -> {
                    manager.remove(proxy);
                    return "Proxy deleted.";
                });
            }
        }, Component.literal("Delete proxy?"), Component.literal("Remove " + proxy.name() + "?" + detail),
                Component.translatable("selectServer.delete"), CommonComponents.GUI_CANCEL));
    }

    @Override
    void succeeded(String message) {
        status(message, GREEN);
        rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        graphics.centeredText(font, title, width / 2, 9, -1);
        if (manager.unavailable()) {
            graphics.centeredText(font, "Multiplayer connections blocked", width / 2, height / 2 - 12, RED);
            graphics.centeredText(font, "Check config/spectrum/proxies.json and retry.", width / 2, height / 2 + 2, GRAY);
            return;
        }
        final SavedProxy active = manager.active();
        final String summary = active == null ? "No proxy active" : "Active: " + active.name();
        graphics.text(font, font.plainSubstrByWidth(summary, 200), width / 2 - 154, 28, active == null ? GRAY : GREEN);
        if (list.children().isEmpty()) {
            final int y = list.getY() + list.getHeight() / 2 - 12;
            graphics.centeredText(font, "No saved proxies", width / 2, y, -1);
            graphics.centeredText(font, "Add a proxy to use it for multiplayer.", width / 2, y + 14, GRAY);
        }
        drawStatus(graphics, height - 74);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
