/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.alt.AltManager;
import best.spectrum.client.alt.AltSessions;
import best.spectrum.client.alt.MinecraftAuth;
import best.spectrum.client.alt.SavedAlt;
import best.spectrum.client.config.AltAccounts;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.List;

public final class AltManagerScreen extends AccountScreen {
    final AltAccounts accounts = AltAccounts.getInstance();
    final AltManager manager = new AltManager(accounts, new MinecraftAuth());
    private boolean started;
    private boolean loaded;
    private String selectedId;
    private AltList list;
    private Button login;
    private Button manage;
    private ResolvableProfile current;

    public AltManagerScreen() {
        super("Accounts");
    }

    @Override
    protected void init() {
        final int left = width / 2 - 154;
        final int bottom = height - 28;
        current = ResolvableProfile.createResolved(minecraft.getGameProfile());
        final CycleButton<Boolean> recording = addRenderableWidget(CycleButton.onOffBuilder(accounts.recordsHypixelBans())
                .create(left + 144, 22, 164, 20, Component.literal("Record Hypixel Bans"),
                        (button, enabled) -> runTask("Saving...", "Could not save your preference.", () -> {
                            accounts.setRecordHypixelBans(enabled);
                            return enabled;
                        }, saved -> show("", GRAY))));
        recording.active = loaded;
        recording.setTooltip(Tooltip.create(Component.literal("Save ban notices from Hypixel disconnects for these accounts.")));
        list = addRenderableWidget(new AltList(this, width, height - 126));
        login = button("Log In", left, bottom - 24, 100, this::login);
        button("Add Account...", left + 104, bottom - 24, 100,
                () -> minecraft.gui.setScreen(new AddAccountScreen(this))).active = loaded;
        button("Import...", left + 208, bottom - 24, 100,
                () -> minecraft.gui.setScreen(new ImportScreen(this))).active = loaded;

        manage = button("Manage...", left, bottom, 76,
                () -> minecraft.gui.setScreen(new ManageAccountScreen(this, list.selected())));
        final Button cleanup = button("Delete Invalid", left + 80, bottom, 86,
                () -> confirmDelete(accounts.accounts().stream().filter(SavedAlt::invalid).toList()));
        cleanup.active = loaded && accounts.accounts().stream().anyMatch(SavedAlt::invalid);
        final Button restore = button("Restore", left + 170, bottom, 68, this::restore);
        restore.active = AltSessions.isManaged(minecraft.getUser());
        restore.setTooltip(Tooltip.create(Component.literal("Restore the original session for "
                + AltSessions.original().getName())));
        button(CommonComponents.GUI_DONE, left + 242, bottom, 66, this::onClose);
        list.populate(loaded ? accounts.accounts() : List.of(), selectedId);
        if (!started) {
            started = true;
            runTask("Loading accounts...", "Could not read accounts.json. Check the file.",
                    () -> {
                        accounts.load();
                        return null;
                    }, ignored -> {
                        loaded = true;
                        status("", GRAY);
                        rebuildWidgets();
                    });
        }
    }

    @Override
    protected void setInitialFocus() {
        if (list.selected() != null) {
            setInitialFocus(list);
        } else {
            super.setInitialFocus();
        }
    }

    void select(SavedAlt account) {
        if (account != null) {
            selectedId = account.id();
        }
        login.active = account != null && !busy();
        manage.active = login.active;
    }

    void login() {
        final SavedAlt account = list.selected();
        if (account == null || busy()) return;
        runTask("Signing in as " + account.username() + "...", "Could not sign in. Check your connection.",
                () -> prepare(manager.authenticate(account, false)), this::apply);
    }

    void apply(AltSessions.Prepared session) {
        session.apply();
        selectedId = accounts.accounts().stream().filter(account -> account.uuid().equals(session.user().getProfileId()))
                .map(SavedAlt::id).findFirst().orElse(null);
        show("Signed in as " + session.user().getName() + ".", GREEN);
    }

    private void restore() {
        AltSessions.restore();
        show("Restored the original session.", GREEN);
    }

    void confirmDelete(List<SavedAlt> targets) {
        if (targets.isEmpty()) return;
        final String description = targets.size() == 1 ? targets.getFirst().username() : targets.size() + " invalid accounts";
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            minecraft.gui.setScreen(this);
            if (confirmed) {
                runTask("Removing saved accounts...", "Could not save the account list.",
                        () -> accounts.remove(targets), count -> {
                            if (count != targets.size()) {
                                show("Account list changed. Removed " + count + " of " + targets.size() + ".", GOLD);
                            } else {
                                show(count == 1 ? "Account removed." : "Removed " + count + " accounts.", GREEN);
                            }
                        });
            }
        }, Component.literal(targets.size() == 1 ? "Delete saved account?" : "Delete invalid accounts?"),
                Component.literal("This removes " + description + " from Accounts and deletes the saved tokens."),
                Component.literal("Delete"), CommonComponents.GUI_CANCEL));
    }

    void show(String message, int color) {
        status(message, color);
        if (minecraft.gui.screen() == this) {
            rebuildWidgets();
        } else {
            minecraft.gui.setScreen(this);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        graphics.centeredText(font, title, width / 2, 9, -1);
        PlayerFaceExtractor.extractRenderState(graphics, current, width / 2 - 154, 22, 20);
        graphics.text(font, "Signed in as", width / 2 - 129, 22, GRAY);
        graphics.text(font, minecraft.getUser().getName(), width / 2 - 129, 33, -1);
        if (loaded && list.children().isEmpty()) {
            final int y = list.getY() + list.getHeight() / 2 - 12;
            graphics.centeredText(font, "No saved accounts", width / 2, y, -1);
            graphics.centeredText(font, "Add an account or import one from a file.", width / 2, y + 14, GRAY);
        }
        drawStatus(graphics, height - 70);
    }

    @Override
    public void onClose() {
        // The title screen caches multiplayer eligibility and Realms notifications.
        minecraft.gui.setScreen(new TitleScreen());
    }
}
