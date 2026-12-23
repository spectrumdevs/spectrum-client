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
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.impl.client.modules.UI;
import best.spectrum.client.module.impl.player.modules.clutch.Clutch;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ModuleProfileCodec {
    private final ModuleManager modules;

    ModuleProfileCodec(ModuleManager modules) {
        this.modules = modules;
    }

    Profile decode(JsonObject encoded, boolean restoreClones) {
        final List<State> states = new ArrayList<>();
        final Map<CloneId, JsonObject> entries = new HashMap<>();
        boolean malformed = false;
        for (final Module module : modules.modules()) {
            if (module instanceof ClickGUI || module.isClone()) {
                continue;
            }
            final State state = decodeModule(module, encoded.get(module.id()));
            malformed |= state.malformed();
            states.add(state);
        }

        final JsonElement encodedClones = encoded.get("clones");
        if (encodedClones instanceof JsonArray clones) {
            for (final JsonElement encodedClone : clones) {
                final JsonObject entry = objectOrEmpty(encodedClone);
                final Module original = readCloneSource(entry.get("source"));
                final int number = readCloneNumber(entry.get("number"));
                if (original == null || number < 1
                        || entries.putIfAbsent(new CloneId(original, number), entry) != null) {
                    malformed = true;
                    continue;
                }

                final Module module = restoreClones ? modules.createClone(original, number) : original;
                final State state = decodeModule(module, entry);
                malformed |= state.malformed();
                if (restoreClones) {
                    states.add(state);
                }
            }
        } else if (encodedClones != null) {
            malformed = true;
        }

        return new Profile(states, entries, malformed);
    }

    private Module readCloneSource(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isString()) {
            final Module module = modules.find(value.getAsString()).orElse(null);
            if (module != null && !module.isClone() && modules.canClone(module)) {
                return module;
            }
        }
        return null;
    }

    private static int readCloneNumber(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isNumber()) {
            try {
                return value.getAsBigDecimal().intValueExact();
            } catch (NumberFormatException | ArithmeticException invalid) {
                return 0;
            }
        }
        return 0;
    }

    private static State decodeModule(Module module, JsonElement encoded) {
        final JsonObject entry = objectOrEmpty(encoded);
        final List<Runnable> updates = new ArrayList<>();
        boolean malformed = encoded != null && !encoded.isJsonObject();
        if (!(module instanceof HUD)) {
            malformed |= decodeSettings(module, entry.get("settings"), updates);
        }
        boolean enabled = false;
        if (module.isToggleable()) {
            malformed |= decodeSetting(module.keybindSetting(), entry.get("keybind"), updates);
            malformed |= decodeSetting(module.keybindModeSetting(), entry.get("keybind-mode"), updates);
            enabled = module.enabledByDefault();
            final JsonElement encodedEnabled = entry.get("enabled");
            if (encodedEnabled instanceof JsonPrimitive value && value.isBoolean()) {
                enabled = value.getAsBoolean();
            } else if (encodedEnabled != null) {
                malformed = true;
            }
        }
        return new State(module, enabled, updates, malformed);
    }

    private static boolean decodeSettings(Module module, JsonElement encoded, List<Runnable> updates) {
        final JsonObject settings = objectOrEmpty(encoded);
        if (module instanceof Clutch && settings.get("auto-swap") instanceof JsonPrimitive legacy && legacy.isBoolean()) {
            if (!settings.has("swap")) {
                settings.addProperty("swap", (legacy.getAsBoolean() ? Mode.NORMAL : Mode.NONE).name());
            }
            settings.remove("auto-swap");
        }
        boolean malformed = encoded != null && !encoded.isJsonObject();
        for (final SettingGroup group : module.groups()) {
            for (final Setting<?> setting : group.settings()) {
                JsonElement value = settings.get(setting.id());
                // Older profiles expressed Minecraft's font size relative to a nine-unit line.
                if (value == null && module instanceof UI && setting.id().equals("font-scale")
                        && settings.get("size") instanceof JsonPrimitive size && size.isNumber()) {
                    value = new JsonPrimitive(Math.round(size.getAsDouble() * 100 / 9));
                }
                malformed |= decodeSetting(setting, value, updates);
            }
        }
        return malformed;
    }

    private static boolean decodeSetting(Setting<?> setting, JsonElement encoded, List<Runnable> updates) {
        final SettingsJsonCodec.Decoded<Runnable> decoded = SettingsJsonCodec.decode(setting, encoded);
        updates.add(decoded.value());
        return decoded.malformed();
    }

    static void copySettings(Module source, Module clone) {
        final List<Runnable> updates = new ArrayList<>();
        decodeSettings(clone, encodeSettings(source), updates);
        updates.forEach(Runnable::run);
    }

    void encode(JsonObject target, Profile previous) {
        if (target.get("ui") instanceof JsonObject ui && ui.get("settings") instanceof JsonObject font) {
            font.remove("size");
        }

        final JsonObject encoded = new JsonObject();
        final JsonArray clones = new JsonArray();
        for (final Module module : modules.modules()) {
            if (module instanceof ClickGUI) {
                continue;
            }
            final JsonObject entry = new JsonObject();
            if (module.isClone()) {
                entry.addProperty("source", module.original().id());
                entry.addProperty("number", module.cloneNumber());
            }
            if (module.isToggleable()) {
                entry.addProperty("enabled", module.isEnabled() && !modules.isHeld(module));
                entry.add("keybind", SettingsJsonCodec.encode(module.keybindSetting()));
                entry.add("keybind-mode", SettingsJsonCodec.encode(module.keybindModeSetting()));
            }
            if (!(module instanceof HUD)) {
                entry.add("settings", encodeSettings(module));
            }
            if (module.isClone()) {
                // Match by identity so unknown settings survive clone reordering and removal.
                final CloneId id = new CloneId(module.original(), module.cloneNumber());
                final JsonObject existing = previous.clones().getOrDefault(id, new JsonObject());
                JsonFile.mergeChanges(existing, entry);
                clones.add(existing);
            } else {
                encoded.add(module.id(), entry);
            }
        }
        encoded.add("clones", clones);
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

    record Profile(List<State> states, Map<CloneId, JsonObject> clones, boolean malformed) {
    }

    record State(Module module, boolean enabled, List<Runnable> settings, boolean malformed) {
    }

    private record CloneId(Module source, int number) {
    }
}
