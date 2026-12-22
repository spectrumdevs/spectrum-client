/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.Teams;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AuraTeams {
    private static final Pattern BED_WARS_TAG = Pattern.compile("^\\s*(?:\\[[^]]*]\\s*)*([RBGYAWPS])\\s");

    private AuraTeams() {
    }

    static boolean isTeammate(Player player, Entity target, Teams mode) {
        if (mode == Teams.NONE) return false;
        if (player.isAlliedTo(target)) return true;

        return mode == Teams.HYPIXEL && target instanceof Player other
                && matches(player.getDisplayName(), player.getScoreboardName(),
                        other.getDisplayName(), other.getScoreboardName());
    }

    private static boolean matches(Component ownName, String ownUsername, Component otherName, String otherUsername) {
        final Name own = parse(ownName, ownUsername);
        final Name other = parse(otherName, otherUsername);
        if (own.tag != null && other.tag != null) return own.tag.equals(other.tag);
        return own.color != null && own.color.equals(other.color);
    }

    private static Name parse(Component name, String username) {
        if (name == null || username == null || username.isEmpty()) return new Name(null, null);

        // A username can span styled siblings and include legacy formatting after a rank.
        final StringBuilder plain = new StringBuilder();
        final List<TextColor> colors = new ArrayList<>();
        StringDecomposer.iterateFormatted(name, Style.EMPTY, (index, style, codePoint) -> {
            plain.appendCodePoint(codePoint);
            for (int i = 0; i < Character.charCount(codePoint); i++) {
                colors.add(style.getColor());
            }
            return true;
        });

        final int start = plain.lastIndexOf(username);
        final Matcher tag = BED_WARS_TAG.matcher(plain);
        final boolean inRank = plain.lastIndexOf("[", start) > plain.lastIndexOf("]", start);
        return new Name(tag.find() && tag.start(1) != start ? tag.group(1) : null,
                start < 0 || inRank ? null : colors.get(start));
    }

    private record Name(String tag, TextColor color) {
    }
}
