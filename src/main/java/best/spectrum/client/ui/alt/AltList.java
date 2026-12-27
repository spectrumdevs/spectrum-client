/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.alt.HypixelBan;
import best.spectrum.client.alt.SavedAlt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ResolvableProfile;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static best.spectrum.client.ui.alt.AccountScreen.GOLD;
import static best.spectrum.client.ui.alt.AccountScreen.GRAY;
import static best.spectrum.client.ui.alt.AccountScreen.GREEN;
import static best.spectrum.client.ui.alt.AccountScreen.RED;

final class AltList extends ObjectSelectionList<AltList.Row> {
    private final AltManagerScreen screen;

    AltList(AltManagerScreen screen, int width, int height) {
        super(Minecraft.getInstance(), width, height, 50, 40);
        this.screen = screen;
    }

    void populate(List<SavedAlt> accounts, String selectedId) {
        Row selected = null;
        for (final SavedAlt account : accounts) {
            final Row row = new Row(account);
            addEntry(row, row.ban == null ? 40 : 51);
            if (account.id().equals(selectedId) || (selectedId == null && row.current)) {
                selected = row;
            }
        }
        setSelected(selected == null && !children().isEmpty() ? children().getFirst() : selected);
    }

    @Override
    public int getRowWidth() {
        return Math.min(308, getWidth() - 32);
    }

    SavedAlt selected() {
        return getSelected() == null ? null : getSelected().account;
    }

    @Override
    public void setSelected(Row row) {
        super.setSelected(row);
        screen.select(selected());
    }

    static ResolvableProfile profile(SavedAlt account) {
        return account.isPending() ? ResolvableProfile.createUnresolved(account.username())
                : ResolvableProfile.createUnresolved(account.uuid());
    }

    static String summary(SavedAlt account) {
        if (account.invalid()) return "Invalid credentials";
        if (account.isPending()) return "Unverified · Log in to check this account";
        final String method = account.credentials().canRefresh() ? "Microsoft" : "Access token";
        if (account.expiresAt() == 0) return method + " · Expiry unknown";
        final long seconds = account.expiresAt() - Instant.now().getEpochSecond();
        if (seconds <= 0) return method + (account.credentials().canRefresh() ? " · Refresh available" : " · Expired");
        final Duration remaining = Duration.ofSeconds(seconds);
        final String time = remaining.toHours() > 0 ? remaining.toHours() + "h " + remaining.toMinutesPart() + "m"
                : remaining.toMinutes() > 0 ? remaining.toMinutes() + "m" : "<1m";
        return method + " · Expires in " + time;
    }

    final class Row extends ObjectSelectionList.Entry<Row> {
        private final SavedAlt account;
        private final ResolvableProfile head;
        private final boolean current;
        private final HypixelBan ban;

        Row(SavedAlt account) {
            this.account = account;
            head = profile(account);
            current = account.uuid().equals(minecraft.getUser().getProfileId());
            ban = screen.accounts.recordsHypixelBans() && account.hypixelUnbanAt() != null
                    ? new HypixelBan(account.hypixelUnbanAt()) : null;
        }

        @Override
        public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
            final int x = getContentX() + 38;
            final int y = getContentY() + 2;
            PlayerFaceExtractor.extractRenderState(graphics, head, getContentX() + 1, getContentYMiddle() - 16, 32);
            graphics.text(minecraft.font, account.username(), x, y, -1);
            if (current) {
                graphics.text(minecraft.font, "Current", getContentRight() - minecraft.font.width("Current") - 4, y, GREEN);
            }
            final int color = account.invalid() ? RED : account.isExpired() || account.isPending() ? GOLD : GRAY;
            graphics.text(minecraft.font, summary(account), x, y + 11, color);
            graphics.text(minecraft.font, minecraft.font.plainSubstrByWidth(account.credentials().source(),
                    getContentRight() - x), x, y + 22, GRAY);
            if (ban != null) {
                final long now = Instant.now().getEpochSecond();
                final boolean expired = ban.unbanAtEpochSeconds() > 0 && ban.unbanAtEpochSeconds() <= now;
                graphics.text(minecraft.font, ban.label(now), x, y + 33, expired ? GRAY : RED);
            }
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (!event.isLeftMouse()) return false;
            if (doubleClick && getSelected() == this) {
                screen.login();
            }
            return super.mouseClicked(event, doubleClick);
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (!event.isSelection()) return super.keyPressed(event);
            screen.login();
            return true;
        }

        @Override
        public Component getNarration() {
            return Component.literal(account.username() + (current ? ", current" : "") + ", " + summary(account)
                    + (ban == null ? "" : ", " + ban.label(Instant.now().getEpochSecond())));
        }
    }
}
