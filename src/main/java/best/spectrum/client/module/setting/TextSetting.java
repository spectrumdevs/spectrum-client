/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.setting;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

public final class TextSetting extends Setting<String> {
    private final Supplier<List<String>> choices;
    private final String choicePlaceholder;

    private TextSetting(Builder builder) {
        super(builder);
        choices = builder.choices;
        choicePlaceholder = builder.choicePlaceholder;
    }

    public static Builder builder(String key) {
        return new Builder(key);
    }

    public boolean hasChoices() {
        return choices != null;
    }

    public String choicePlaceholder() {
        return choicePlaceholder;
    }

    public List<String> choices() {
        return choices == null ? List.of() : choices.get();
    }

    public static final class Builder extends Setting.Builder<String, Builder> {
        private Supplier<List<String>> choices;
        private String choicePlaceholder;

        private Builder(String key) {
            super(key, "");
        }

        public Builder choices(Supplier<List<String>> choices, String placeholder) {
            this.choices = Objects.requireNonNull(choices, "choices");
            choicePlaceholder = Objects.requireNonNull(placeholder, "placeholder");
            return this;
        }

        @Override
        Builder self() {
            return this;
        }

        public TextSetting build() {
            return new TextSetting(this);
        }
    }
}
