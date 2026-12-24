/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

public abstract class Module {
    public enum Capability {
        TOGGLEABLE,
        SETTINGS_ONLY,
        ALWAYS_ON
    }

    private static final Pattern PASCAL_CASE = Pattern.compile("[A-Z][A-Za-z0-9]*");
    private static final Pattern ACRONYM_BOUNDARY = Pattern.compile("([A-Z])([A-Z][a-z])");
    private static final Pattern WORD_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    private String name;
    private String id;
    private Module original = this;
    private int cloneNumber;
    private final String description;
    private final Capability capability;
    private final boolean enabledByDefault;
    private final SettingGroup.Builder general = SettingGroup.builder("general");
    private final SettingGroup.Builder render = SettingGroup.builder("render");
    private List<SettingGroup> groups = new ArrayList<>();
    private ModuleCategory category;
    private final KeybindSetting keybind = KeybindSetting.builder("bind")
            .displayName("Key")
            .description("Bind a key, middle mouse button or side button")
            .build();
    private final EnumSetting<Keybind.Mode> keybindMode = EnumSetting.builder("keybind-mode", Keybind.Mode.class)
            .displayName("Mode")
            .description("Toggle on each press or hold to enable until release")
            .defaultValue(Keybind.Mode.TOGGLE)
            .build();
    private boolean enabled;
    private boolean transitioning;

    protected Module(String name, String description) {
        this(name, description, false);
    }

    protected Module(String name, String description, boolean enabledByDefault) {
        this(name, description, Capability.TOGGLEABLE, enabledByDefault);
    }

    protected Module(String name, String description, Capability capability) {
        this(name, description, capability, capability == Capability.ALWAYS_ON);
    }

    private Module(String name, String description, Capability capability, boolean enabledByDefault) {
        if (!PASCAL_CASE.matcher(name).matches()) {
            throw new IllegalArgumentException("Module name must be PascalCase: " + name);
        }
        this.name = name;
        id = WORD_BOUNDARY.matcher(ACRONYM_BOUNDARY.matcher(name).replaceAll("$1-$2"))
                .replaceAll("$1-$2").toLowerCase(Locale.ROOT);
        this.description = Objects.requireNonNull(description);
        this.capability = Objects.requireNonNull(capability);
        this.enabledByDefault = enabledByDefault;
        enabled = capability == Capability.ALWAYS_ON;
    }

    protected final void addSettings(Setting<?>... settings) {
        requireUnregisteredSettings();
        List.of(settings).forEach(general::add);
    }

    protected final void addRenderSettings(Setting<?>... settings) {
        requireUnregisteredSettings();
        List.of(settings).forEach(render::add);
    }

    protected final void addGroup(SettingGroup group) {
        requireUnregisteredSettings();
        groups.add(Objects.requireNonNull(group));
    }

    private void requireUnregisteredSettings() {
        if (category != null) {
            throw new IllegalStateException("Module settings are already registered: " + id);
        }
    }

    public final String name() {
        return name;
    }

    public final String id() {
        return id;
    }

    public final boolean isClone() {
        return original != this;
    }

    public final Module original() {
        return original;
    }

    public final int cloneNumber() {
        return cloneNumber;
    }

    final void identifyClone(Module source, int number) {
        if (category != null || isClone() || source.getClass() != getClass() || number < 1) {
            throw new IllegalArgumentException("Invalid module clone: " + id);
        }
        original = source;
        cloneNumber = number;
        id = source.id() + "-" + number;
        name = source.name() + " #" + number;
    }

    public final String description() {
        return description;
    }

    /** Return null to display the first mode in the module list. */
    public @Nullable String hudSuffix() {
        return null;
    }

    public final ModuleCategory category() {
        return category;
    }

    public final List<SettingGroup> groups() {
        if (category != null) return groups;

        final List<SettingGroup> ordered = new ArrayList<>();
        if (!general.isEmpty()) {
            ordered.add(general.build());
        }
        if (!render.isEmpty()) {
            ordered.add(render.build());
        }
        ordered.addAll(groups);
        return List.copyOf(ordered);
    }

    public final boolean isEnabled() {
        return enabled;
    }

    public final boolean isToggleable() {
        return capability == Capability.TOGGLEABLE;
    }

    public final boolean isEligibleForEvents() {
        return enabled && !transitioning;
    }

    public final boolean enabledByDefault() {
        return !isClone() && enabledByDefault;
    }

    public final Keybind keybind() {
        return keybind.get();
    }

    public final KeybindSetting keybindSetting() {
        return keybind;
    }

    public final EnumSetting<Keybind.Mode> keybindModeSetting() {
        return keybindMode;
    }

    protected void onEnable() {
    }

    protected void onDisable() {
    }

    final void validateRegistration() {
        if (category != null) {
            throw new IllegalStateException("Module is already registered: " + id);
        }
        Set<String> groupIds = new HashSet<>();
        Set<String> settingIds = new HashSet<>();
        for (SettingGroup group : groups()) {
            if (!groupIds.add(group.id())) {
                throw new IllegalArgumentException("Duplicate setting group " + group.id() + " in " + id);
            }
            for (Setting<?> setting : group.settings()) {
                if (!settingIds.add(setting.id())) {
                    throw new IllegalArgumentException("Duplicate setting " + setting.id() + " in " + id);
                }
            }
        }
    }

    final void register(ModuleCategory category) {
        if (capability != Capability.SETTINGS_ONLY) {
            EventManager.getInstance().register(this);
        }
        groups = groups();
        this.category = category;
    }

    final void setEnabled(boolean enabled) {
        requireToggleable();
        if (transitioning) {
            throw new IllegalStateException("Reentrant lifecycle transition: " + id);
        }
        if (this.enabled == enabled) {
            return;
        }

        boolean previous = this.enabled;
        this.enabled = enabled;
        transitioning = true;
        boolean completed = false;
        try {
            if (enabled) {
                onEnable();
            } else {
                onDisable();
            }
            completed = true;
        } finally {
            if (!completed) {
                this.enabled = previous;
            }
            transitioning = false;
        }
    }

    final void setKeybind(Keybind keybind) {
        requireToggleable();
        this.keybind.set(keybind);
    }

    private void requireToggleable() {
        if (!isToggleable()) {
            throw new IllegalArgumentException(name + " is a settings-only module");
        }
    }
}
