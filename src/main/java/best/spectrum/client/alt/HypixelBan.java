/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record HypixelBan(long unbanAtEpochSeconds) {
    // Message layouts: https://github.com/MachineKillin/MSMC/blob/main/MSMC.py
    private static final Pattern TEMPORARY = Pattern.compile(
            "^You are temporarily banned for ((?:\\d+[dhms]\\s*)+)from this server!", Pattern.CASE_INSENSITIVE);
    private static final Pattern PERMANENT = Pattern.compile(
            "^You are permanently banned from this server!", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT = Pattern.compile("(\\d+)([dhms])", Pattern.CASE_INSENSITIVE);

    public HypixelBan {
        if (unbanAtEpochSeconds < 0) {
            throw new IllegalArgumentException("Ban deadline must not be negative");
        }
    }

    public static boolean isHypixel(String host) {
        final String normalized = host.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
        return normalized.equals("hypixel.net") || normalized.endsWith(".hypixel.net");
    }

    public static Optional<HypixelBan> parse(String message, long now) {
        final String plain = message.replaceAll("(?i)§[0-9A-FK-ORX]", "").replaceAll("\\s+", " ").trim();
        if (PERMANENT.matcher(plain).find()) {
            return Optional.of(new HypixelBan(0));
        }
        final Matcher temporary = TEMPORARY.matcher(plain);
        if (!temporary.find()) {
            return Optional.empty();
        }
        try {
            final Matcher units = UNIT.matcher(temporary.group(1));
            long seconds = 0;
            while (units.find()) {
                final long multiplier = switch (units.group(2).toLowerCase(Locale.ROOT)) {
                    case "d" -> 86400;
                    case "h" -> 3600;
                    case "m" -> 60;
                    default -> 1;
                };
                seconds = Math.addExact(seconds, Math.multiplyExact(Long.parseLong(units.group(1)), multiplier));
            }
            return Optional.of(new HypixelBan(Math.addExact(now, seconds)));
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return Optional.empty();
        }
    }

    public String label(long now) {
        if (unbanAtEpochSeconds == 0) {
            return "Hypixel: permanently banned";
        }
        final long remaining = Math.max(0, unbanAtEpochSeconds - now);
        if (remaining == 0) {
            return "Hypixel: ban expired";
        }
        return "Hypixel: unban in " + remaining / 86400 + "d " + remaining / 3600 % 24
                + "h " + remaining / 60 % 60 + "m " + remaining % 60 + "s";
    }
}
