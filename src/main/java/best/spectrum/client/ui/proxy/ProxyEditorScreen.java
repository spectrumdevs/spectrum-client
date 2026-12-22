/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.proxy;

import best.spectrum.client.proxy.SavedProxy;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.function.Consumer;

final class ProxyEditorScreen extends ProxyScreen {
    private final ProxyManagerScreen parent;
    private final SavedProxy previous;
    private SavedProxy.Type type = SavedProxy.Type.AUTO;
    private EditBox nameField;
    private String name = "";
    private String address = "";
    private String username = "";
    private String password = "";

    ProxyEditorScreen(ProxyManagerScreen parent, SavedProxy previous) {
        super(previous == null ? "Add Proxy" : "Edit Proxy");
        this.parent = parent;
        this.previous = previous;
        if (previous != null) {
            type = previous.lastKnownType();
            name = previous.name();
            address = previous.address();
            username = previous.username();
            password = previous.password();
        }
    }

    @Override
    protected void init() {
        final int left = width / 2 - 128;
        final int y = height / 2 - 83;
        nameField = field("Name", left, y, 132, name, value -> name = value);
        nameField.setHint(Component.literal("Optional"));
        final CycleButton<SavedProxy.Type> protocol = addRenderableWidget(CycleButton.builder(
                        (SavedProxy.Type value) -> Component.literal(value == SavedProxy.Type.AUTO ? "Auto" : value.name()), type)
                .withValues(SavedProxy.Type.values()).displayOnlyValue()
                .create(left + 136, y, 120, 20, Component.literal("Protocol"), (button, value) -> {
                    type = value;
                    status("", GRAY);
                }));
        protocol.setTooltip(Tooltip.create(Component.literal(
                "Auto tests the proxy with api.ipify.org when you select Use Proxy.")));
        field("Address", left, y + 36, 256, address, value -> address = value)
                .setHint(Component.literal("host:port"));
        field("Username", left, y + 72, 256, username, value -> username = value)
                .setHint(Component.literal("Optional"));
        final EditBox secret = addRenderableWidget(new EditBox(font, left, y + 108, 256, 20, Component.literal("Password")) {
            @Override
            protected MutableComponent createNarrationMessage() {
                return getMessage().copy();
            }

            @Override
            public boolean keyPressed(KeyEvent event) {
                return event.isCopy() || event.isCut() || super.keyPressed(event);
            }
        });
        secret.setMaxLength(1024);
        secret.setValue(password);
        secret.setHint(Component.literal("Optional"));
        secret.addFormatter((value, cursor) -> FormattedCharSequence.forward("•".repeat(value.length()), Style.EMPTY));
        secret.setResponder(value -> {
            password = value;
            status("", GRAY);
        });

        button(Component.literal("Save"), left, y + 176, 126, this::save);
        button(CommonComponents.GUI_CANCEL, left + 130, y + 176, 126, this::onClose);
    }

    private EditBox field(String label, int x, int y, int width, String text, Consumer<String> change) {
        final EditBox field = addRenderableWidget(new EditBox(font, x, y, width, 20, Component.literal(label)));
        field.setMaxLength(1024);
        field.setValue(text);
        field.setResponder(change.andThen(value -> status("", GRAY)));
        return field;
    }

    @Override
    protected void setInitialFocus() {
        setInitialFocus(nameField);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation() && getFocused() instanceof EditBox) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    private void save() {
        final SavedProxy proxy;
        try {
            proxy = new SavedProxy(name, address, username, password, type,
                    previous == null ? null : previous.sessionId());
        } catch (IllegalArgumentException invalid) {
            status(invalid.getMessage(), RED);
            return;
        }
        runTask("Saving proxy...", "Could not save proxies.json.", () -> {
            manager.save(previous, proxy);
            return proxy.name();
        });
    }

    @Override
    void succeeded(String name) {
        parent.saved(name);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        final int left = width / 2 - 128;
        final int y = height / 2 - 83;
        graphics.centeredText(font, title, width / 2, y - 28, -1);
        graphics.text(font, "Name", left, y - 11, GRAY);
        graphics.text(font, "Protocol", left + 136, y - 11, GRAY);
        graphics.text(font, "Address", left, y + 25, GRAY);
        graphics.text(font, "Username", left, y + 61, GRAY);
        graphics.text(font, "Password", left, y + 97, GRAY);
        graphics.centeredText(font, "IPRoyal residential sessions are sticky by default.", width / 2, y + 134, GRAY);
        graphics.centeredText(font, "Elsewhere, replace the session ID with {session}.", width / 2, y + 145, GRAY);
        drawStatus(graphics, y + 159);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
