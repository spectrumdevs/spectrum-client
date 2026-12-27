/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.setting;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

record SettingName(String id, String displayName) {
    private static final Pattern KEY = Pattern.compile("[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*");
    private static final Set<String> MINOR_WORDS = Set.of(
            "a", "an", "the", "and", "but", "or", "nor", "as", "at", "by", "for", "in", "of", "on", "to");

    static SettingName fromKey(String key) {
        Objects.requireNonNull(key, "key");
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Expected hyphen-separated alphanumeric tokens: " + key);
        }

        final StringJoiner displayName = new StringJoiner(" ");
        final String[] tokens = key.split("-");
        for (int i = 0; i < tokens.length; i++) {
            final String token = tokens[i];
            if (i > 0 && i < tokens.length - 1 && MINOR_WORDS.contains(token)) {
                displayName.add(token);
            } else {
                displayName.add(Character.toUpperCase(token.charAt(0)) + token.substring(1));
            }
        }
        return new SettingName(key.toLowerCase(Locale.ROOT), displayName.toString());
    }
}
