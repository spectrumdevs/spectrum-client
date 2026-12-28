/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record TeamName(@Nullable String tag, @Nullable TextColor color) {
    private static final Pattern BED_WARS_TAG = Pattern.compile("^\\s*(?:\\[[^]]*]\\s*)*([RBGYAWPS])\\s");

    public static TeamName of(Player player) {
        return parse(player.getDisplayName(), player.getScoreboardName());
    }

    public boolean matches(TeamName other) {
        if (tag != null && other.tag != null) return tag.equals(other.tag);
        return color != null && color.equals(other.color);
    }

    public static TeamName parse(@Nullable Component name, String username) {
        if (name == null || username == null || username.isEmpty()) return new TeamName(null, null);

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
        return new TeamName(tag.find() && tag.start(1) != start ? tag.group(1) : null,
                start < 0 || inRank ? null : colors.get(start));
    }
}
