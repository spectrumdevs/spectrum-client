/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.alt.Credentials;
import com.mojang.blaze3d.Blaze3D;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

final class AddAccountScreen extends AccountScreen {
    private static final String CLIENT_ID = FabricLoader.getInstance().getModContainer(SpectrumClient.MOD_ID)
            .orElseThrow().getMetadata().getCustomValue("spectrum:microsoft_client_id").getAsString();
    private final AltManagerScreen parent;
    private boolean manual = CLIENT_ID.isEmpty();
    private boolean microsoft;
    private boolean live;
    private EditBox token;
    private EditBox clientId;
    private CycleButton<Boolean> endpoint;
    private Button submit;

    AddAccountScreen(AltManagerScreen parent) {
        super("Add Account");
        this.parent = parent;
    }

    @Override
    protected void init() {
        final int x = width / 2 - 120;
        if (!manual) {
            final int y = height / 2 - 18;
            button("Sign in with Microsoft", x, y, 240, () -> runTask("Finish signing in in your browser.",
                    "Could not complete Microsoft sign-in.",
                    () -> prepare(parent.manager.browserLogin(CLIENT_ID, Blaze3D::openUri)), parent::apply));
            button("Use a Token...", x, y + 24, 240, () -> {
                manual = true;
                status("", GRAY);
                rebuildWidgets();
            });
            button(CommonComponents.GUI_CANCEL, x, y + 48, 240, this::onClose);
            return;
        }

        final int y = top();
        addRenderableWidget(CycleButton.booleanBuilder(Component.literal("Microsoft refresh token"),
                        Component.literal("Minecraft access token"), microsoft)
                .create(x, y, 240, 20, Component.literal("Method"), (button, value) -> {
                    token.setValue("");
                    microsoft = value;
                    status("", GRAY);
                    rebuildWidgets();
                }));

        // EditBox's copy constructor truncates the previous value before setMaxLength runs.
        final String previousToken = token == null ? "" : token.getValue();
        token = addRenderableWidget(new EditBox(font, x, y + 36, 240, 20, Component.literal(tokenLabel())) {
            @Override
            protected MutableComponent createNarrationMessage() {
                return getMessage().copy();
            }

            @Override
            public boolean keyPressed(KeyEvent event) {
                return event.isCopy() || event.isCut() || super.keyPressed(event);
            }
        });
        token.setMaxLength(16384);
        token.setValue(previousToken);
        token.addFormatter((value, cursor) -> FormattedCharSequence.forward("•".repeat(value.length()), Style.EMPTY));
        token.setResponder(value -> updateControls());
        if (microsoft) {
            final String previousId = clientId == null ? "" : clientId.getValue();
            clientId = addRenderableWidget(new EditBox(font, x, y + 72, 240, 20, Component.literal("OAuth client ID (optional)")));
            clientId.setMaxLength(256);
            clientId.setHint(Component.literal("Default: Localts"));
            clientId.setValue(previousId);
            clientId.setResponder(value -> updateControls());
            endpoint = addRenderableWidget(CycleButton.booleanBuilder(Component.literal("login.live.com"),
                            Component.literal("login.microsoftonline.com"), live)
                    .create(x, y + 96, 240, 20, Component.literal("Endpoint"), (button, value) -> live = value));
        }
        final int bottom = y + (microsoft ? 144 : 84);
        submit = button("Log In and Save", x, bottom, 118, this::submit);
        button(CommonComponents.GUI_CANCEL, x + 122, bottom, 118, this::onClose);
        updateControls();
    }

    private String tokenLabel() {
        return microsoft ? "Microsoft refresh token" : "Minecraft access token";
    }

    private int top() {
        return height / 2 - (microsoft ? 88 : 58);
    }

    @Override
    protected void setInitialFocus() {
        if (manual) {
            setInitialFocus(token);
        } else {
            super.setInitialFocus();
        }
    }

    private void updateControls() {
        submit.active = !busy() && !token.getValue().isBlank();
        if (microsoft) {
            final boolean useDefault = clientId.getValue().isBlank();
            endpoint.setValue(useDefault || live);
            endpoint.active = !busy() && !useDefault;
        }
    }

    private void submit() {
        if (!submit.active) return;
        final Credentials login = microsoft
                ? Credentials.manualRefresh(token.getValue(), clientId.getValue(), live)
                : Credentials.token(token.getValue(), "Manual");
        token.setValue("");
        runTask("Signing in...", "Could not sign in. Check your connection and token.",
                () -> prepare(parent.manager.add(login)), parent::apply);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (manual && event.isConfirmation() && (getFocused() == token || getFocused() == clientId)) {
            submit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        if (!manual) {
            graphics.centeredText(font, title, width / 2, height / 2 - 69, -1);
            graphics.centeredText(font, "Microsoft sign-in opens in your browser.", width / 2, height / 2 - 48, GRAY);
            graphics.centeredText(font, "Tokens are saved as plain text in accounts.json.", width / 2, height / 2 - 36, GRAY);
            drawStatus(graphics, height / 2 + 60);
            return;
        }
        final int y = top();
        graphics.centeredText(font, title, width / 2, y - 22, -1);
        graphics.text(font, tokenLabel(), width / 2 - 120, y + 24, GRAY);
        if (microsoft) {
            graphics.text(font, "OAuth client ID (optional)", width / 2 - 120, y + 60, GRAY);
        }
        graphics.centeredText(font, "Tokens are saved as plain text in accounts.json.", width / 2, submit.getY() - 18, GRAY);
        drawStatus(graphics, submit.getBottom() + 8);
    }

    @Override
    public void removed() {
        if (token != null) {
            token.setValue("");
        }
        super.removed();
    }

    @Override
    public void onClose() {
        parent.show("", GRAY);
    }
}
