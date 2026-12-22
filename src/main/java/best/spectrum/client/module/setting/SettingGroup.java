/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.setting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class SettingGroup {
    private final SettingName name;
    private final List<Setting<?>> settings;

    private SettingGroup(Builder builder) {
        name = builder.name;
        settings = List.copyOf(builder.settings);
    }

    public static Builder builder(String key) {
        return new Builder(key);
    }

    public String id() {
        return name.id();
    }

    public String displayName() {
        return name.displayName();
    }

    public List<Setting<?>> settings() {
        return settings;
    }

    public static final class Builder {
        private final SettingName name;
        private final List<Setting<?>> settings = new ArrayList<>();

        private Builder(String key) {
            name = SettingName.fromKey(key);
        }

        public Builder add(Setting<?> setting) {
            settings.add(Objects.requireNonNull(setting, "setting"));
            return this;
        }

        public boolean isEmpty() {
            return settings.isEmpty();
        }

        public SettingGroup build() {
            return new SettingGroup(this);
        }
    }
}
