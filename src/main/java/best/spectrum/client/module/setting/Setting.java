/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.setting;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public abstract sealed class Setting<T> permits BooleanSetting, NumberSetting, TextSetting,
        EnumSetting, EnumMultiSelectSetting, RangeSetting, KeybindSetting, RegistrySetting, RegistryMultiSelectSetting,
        ColorSetting {
    private final SettingName name;
    private final String description;
    private final BooleanSupplier visibleWhen;
    private final Runnable onChange;
    private final Predicate<? super T> validator;
    private final UnaryOperator<T> normalize;
    private final T defaultValue;
    private T value;
    private T preview;

    Setting(Builder<T, ?> builder) {
        this(builder, UnaryOperator.identity());
    }

    Setting(Builder<T, ?> builder, UnaryOperator<T> normalize) {
        name = builder.name;
        description = builder.description;
        visibleWhen = builder.visibleWhen;
        onChange = builder.onChange;
        validator = builder.validator;
        this.normalize = normalize;
        defaultValue = prepare(builder.defaultValue);
        value = defaultValue;
    }

    public final String id() {
        return name.id();
    }

    public final String displayName() {
        return name.displayName();
    }

    public final Optional<String> description() {
        return Optional.ofNullable(description);
    }

    public final boolean isVisible() {
        return visibleWhen.getAsBoolean();
    }

    public final T defaultValue() {
        return defaultValue;
    }

    public final T get() {
        return preview != null ? preview : value;
    }

    public final T committedValue() {
        return value;
    }

    // Let renderers see a drag without firing change callbacks on linked settings.
    public final void preview(T value) {
        preview = prepare(value);
    }

    public final void clearPreview() {
        preview = null;
    }

    public final void set(T value) {
        update(prepare(value));
    }

    public final boolean isValid(T value) {
        try {
            prepare(value);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    public final void reset() {
        update(defaultValue);
    }

    private void update(T next) {
        preview = null;
        value = next;
        if (onChange != null) {
            onChange.run();
        }
    }

    private T prepare(T value) {
        if (value == null) {
            throw new IllegalArgumentException(id() + " requires a value");
        }
        final T normalized = normalize.apply(value);
        if (!validator.test(normalized)) {
            throw new IllegalArgumentException("Invalid value for " + id() + ": " + normalized);
        }
        return normalized;
    }

    static <T> T requireChoice(T value, Predicate<? super T> isChoice) {
        if (value == null || !isChoice.test(value)) {
            throw new IllegalArgumentException("Unavailable choice: " + value);
        }
        return value;
    }

    static <T> Set<T> copyChoices(Set<T> values, Predicate<? super T> isChoice) {
        for (T value : values) {
            requireChoice(value, isChoice);
        }
        return Set.copyOf(values);
    }

    public abstract static class Builder<T, B extends Builder<T, B>> {
        private SettingName name;
        private String description;
        private Runnable onChange;
        private BooleanSupplier visibleWhen = () -> true;
        private Predicate<? super T> validator = value -> true;
        T defaultValue;

        Builder(String key, T defaultValue) {
            name = SettingName.fromKey(key);
            this.defaultValue = defaultValue;
        }

        public final B defaultValue(T value) {
            defaultValue = value;
            return self();
        }

        public final B displayName(String label) {
            name = new SettingName(name.id(), Objects.requireNonNull(label));
            return self();
        }

        public final B onChange(Runnable action) {
            onChange = Objects.requireNonNull(action);
            return self();
        }

        public final B description(String description) {
            this.description = Objects.requireNonNull(description, "description");
            return self();
        }

        public final B visibleWhen(BooleanSupplier condition) {
            visibleWhen = Objects.requireNonNull(condition, "condition");
            return self();
        }

        public final B validator(Predicate<? super T> validator) {
            this.validator = Objects.requireNonNull(validator, "validator");
            return self();
        }

        abstract B self();
    }
}
