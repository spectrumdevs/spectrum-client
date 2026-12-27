/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.alt.MinecraftAuth;
import best.spectrum.client.alt.SavedAlt;
import best.spectrum.client.alt.Skins;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.List;
import java.util.concurrent.Callable;

final class ManageAccountScreen extends AccountScreen {
    private final AltManagerScreen parent;
    private final SavedAlt account;
    private final ResolvableProfile head;
    private EditBox name;

    ManageAccountScreen(AltManagerScreen parent, SavedAlt account) {
        super("Manage Account");
        this.parent = parent;
        this.account = account;
        head = AltList.profile(account);
    }

    @Override
    protected void init() {
        final int x = width / 2 - 120;
        final int y = height / 2 - 15;
        name = addRenderableWidget(new EditBox(font, x, y, 150, 20, name, Component.literal("New Minecraft name")));
        name.setMaxLength(16);
        name.setEditable(!account.isPending());
        final Button rename = button("Rename...", x + 154, y, 86, this::confirmRename);
        name.setResponder(value -> rename.active = !account.isPending() && MinecraftAuth.validName(value)
                && !value.equalsIgnoreCase(account.username()));
        name.setValue(name.getValue());

        button("Change Skin...", x, y + 28, 118, () -> minecraft.gui.setScreen(new SkinScreen()))
                .active = !account.isPending();
        button("Refresh Token", x + 122, y + 28, 118,
                () -> update("Refreshing token...", "Token refreshed.", () -> parent.manager.authenticate(account, true)))
                .active = account.credentials().canRefresh();
        button("Delete...", x, y + 52, 118, () -> parent.confirmDelete(List.of(account)));
        button(CommonComponents.GUI_BACK, x + 122, y + 52, 118, this::onClose);
    }

    private void confirmRename() {
        final String requested = name.getValue();
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.gui.setScreen(this);
            if (confirmed) {
                update("Changing name...", "Name changed to " + requested + ".",
                        () -> parent.manager.rename(account, requested));
            }
        }, Component.literal("Rename " + account.username() + " to " + requested + "?"),
                Component.literal("This changes your Minecraft profile name. You may need to wait before changing it again."),
                Component.literal("Change Name"), CommonComponents.GUI_CANCEL));
    }

    private void update(String progress, String success, Callable<SavedAlt> action) {
        final boolean current = account.uuid().equals(minecraft.getUser().getProfileId());
        runTask(progress, "Could not update the account.", () -> {
            final SavedAlt updated = action.call();
            return current ? prepare(updated) : null;
        }, session -> {
            if (session != null) {
                session.apply();
            }
            parent.show(success, GREEN);
        });
    }

    @Override
    void failed(String message) {
        parent.show(message, RED);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        final int x = width / 2 - 120;
        final int y = height / 2 - 15;
        graphics.centeredText(font, title, width / 2, y - 78, -1);
        PlayerFaceExtractor.extractRenderState(graphics, head, x, y - 56, 32);
        graphics.text(font, account.username(), x + 38, y - 51, -1);
        graphics.text(font, AltList.summary(account), x + 38, y - 38, GRAY);
        graphics.text(font, "New Minecraft name", x, y - 12, GRAY);
        drawStatus(graphics, y + 82);
    }

    @Override
    public void onClose() {
        parent.show("", GRAY);
    }

    private final class SkinScreen extends AccountScreen {
        private List<String> skins = List.of();
        private String filename = "";
        private boolean slim;
        private boolean scanned;

        SkinScreen() {
            super("Change Skin");
        }

        @Override
        protected void init() {
            final int x = width / 2 - 120;
            final int y = height / 2 - 35;
            addRenderableWidget(CycleButton.<String>builder(
                            value -> Component.literal(value.isEmpty() ? "No valid skins found" : value), filename)
                    .withValues(skins.isEmpty() ? List.of("") : skins)
                    .displayOnlyValue()
                    .create(x, y, 240, 20, Component.literal("Skin"), (button, value) -> filename = value))
                    .active = !skins.isEmpty();
            addRenderableWidget(CycleButton.booleanBuilder(Component.literal("Slim"), Component.literal("Classic"), slim)
                    .create(x, y + 24, 240, 20, Component.literal("Model"), (button, value) -> slim = value));
            button("Open Folder", x, y + 48, 118, () -> openFolder(parent.accounts.skins()));
            button("Detect Skins", x + 122, y + 48, 118, this::detect);
            button("Upload Skin", x, y + 76, 118, this::upload).active = !filename.isEmpty();
            button(CommonComponents.GUI_BACK, x + 122, y + 76, 118, this::onClose);
            if (!scanned) {
                scanned = true;
                detect();
            }
        }

        private void detect() {
            runTask("Looking for skins...", "Could not read the skins folder.",
                    () -> Skins.detect(parent.accounts.skins()), found -> {
                        skins = found;
                        if (!skins.contains(filename)) {
                            filename = skins.isEmpty() ? "" : skins.getFirst();
                        }
                        status("", GRAY);
                        rebuildWidgets();
                    });
        }

        private void upload() {
            final String selected = filename;
            final boolean slimModel = slim;
            runTask("Uploading skin...", "Could not upload the selected skin.",
                    () -> parent.manager.changeSkin(account, selected, slimModel),
                    updated -> parent.show("Skin updated for " + updated.username() + ".", GREEN));
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics) {
            super.extractRenderState(graphics);
            final int y = height / 2 - 35;
            graphics.centeredText(font, "Change Skin for " + account.username(), width / 2, y - 50, -1);
            graphics.centeredText(font, "Put a 64×64 or 64×32 PNG in the skins folder,", width / 2, y - 29, GRAY);
            graphics.centeredText(font, "then select Detect Skins.", width / 2, y - 17, GRAY);
            drawStatus(graphics, y + 104);
        }

        @Override
        public void onClose() {
            minecraft.gui.setScreen(ManageAccountScreen.this);
        }
    }
}
