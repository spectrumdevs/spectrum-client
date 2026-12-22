/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.ClickGUI;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;

final class ModuleProfileCodec {
    private final ModuleManager modules;

    ModuleProfileCodec(ModuleManager modules) {
        this.modules = modules;
    }

    Profile decode(JsonObject encoded) {
        final List<State> states = new ArrayList<>();
        boolean malformed = false;
        for (final Module module : modules.modules()) {
            if (module instanceof ClickGUI) {
                continue;
            }
            final State state = decodeModule(module, encoded.get(module.id()));
            malformed |= state.malformed();
            states.add(state);
        }

        return new Profile(states, malformed);
    }

    private static State decodeModule(Module module, JsonElement encoded) {
        final JsonObject entry = objectOrEmpty(encoded);
        final SettingsJsonCodec.Decoded<List<Runnable>> settings = decodeSettings(module, entry.get("settings"));
        boolean malformed = encoded != null && !encoded.isJsonObject() || settings.malformed();
        Keybind keybind = Keybind.UNBOUND;
        boolean enabled = false;
        if (module.isToggleable()) {
            final SettingsJsonCodec.Decoded<Keybind> bind =
                    SettingsJsonCodec.decodeKeybind(entry.get("keybind"), Keybind.UNBOUND);
            malformed |= bind.malformed();
            keybind = bind.value();
            enabled = module.enabledByDefault();
            final JsonElement encodedEnabled = entry.get("enabled");
            if (encodedEnabled instanceof JsonPrimitive value && value.isBoolean()) {
                enabled = value.getAsBoolean();
            } else if (encodedEnabled != null) {
                malformed = true;
            }
        }
        return new State(module, enabled, keybind, settings.value(), malformed);
    }

    private static SettingsJsonCodec.Decoded<List<Runnable>> decodeSettings(Module module, JsonElement encoded) {
        final JsonObject settings = objectOrEmpty(encoded);
        final List<Runnable> updates = new ArrayList<>();
        boolean malformed = encoded != null && !encoded.isJsonObject();
        for (final SettingGroup group : module.groups()) {
            for (final Setting<?> setting : group.settings()) {
                final JsonElement value = settings.get(setting.id());
                final SettingsJsonCodec.Decoded<Runnable> decoded = SettingsJsonCodec.decode(setting, value);
                malformed |= decoded.malformed();
                updates.add(decoded.value());
            }
        }
        return new SettingsJsonCodec.Decoded<>(updates, malformed);
    }

    void encode(JsonObject target) {
        final JsonObject encoded = new JsonObject();
        for (final Module module : modules.modules()) {
            if (module instanceof ClickGUI) {
                continue;
            }
            final JsonObject entry = new JsonObject();
            if (module.isToggleable()) {
                entry.addProperty("enabled", module.isEnabled());
                entry.add("keybind", SettingsJsonCodec.encodeKeybind(module.keybind()));
            }
            entry.add("settings", encodeSettings(module));
            encoded.add(module.id(), entry);
        }
        JsonFile.mergeChanges(target, encoded);
    }

    private static JsonObject encodeSettings(Module module) {
        final JsonObject settings = new JsonObject();
        for (final SettingGroup group : module.groups()) {
            for (final Setting<?> setting : group.settings()) {
                settings.add(setting.id(), SettingsJsonCodec.encode(setting));
            }
        }
        return settings;
    }

    private static JsonObject objectOrEmpty(JsonElement encoded) {
        return encoded instanceof JsonObject object ? object : new JsonObject();
    }

    record Profile(List<State> states, boolean malformed) {
    }

    record State(Module module, boolean enabled, Keybind bind, List<Runnable> settings, boolean malformed) {
    }
}
