/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.module.setting.LongSetting;
import best.spectrum.client.module.setting.NumberSetting;
import best.spectrum.client.module.setting.NumericRange;
import best.spectrum.client.module.setting.RangeSetting;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.module.setting.RegistrySetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.color.Rgba;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

final class SettingsJsonCodec {
    private static final List<Modifier> MODIFIERS = List.of(
            new Modifier("ctrl", InputConstants.MOD_CONTROL),
            new Modifier("alt", InputConstants.MOD_ALT),
            new Modifier("shift", InputConstants.MOD_SHIFT),
            new Modifier("super", InputConstants.MOD_SUPER));

    private SettingsJsonCodec() {
    }

    static JsonElement encode(Setting<?> setting) {
        return switch (setting) {
            case BooleanSetting value -> new JsonPrimitive(value.committedValue());
            case TextSetting value -> new JsonPrimitive(value.committedValue());
            case ColorSetting value -> new JsonPrimitive(value.committedValue().toHex());
            case NumberSetting<?> value -> new JsonPrimitive(value.committedValue());
            case EnumSetting<?> value -> new JsonPrimitive(value.committedValue().name());
            case EnumMultiSelectSetting<?> value ->
                    encodeNames(value.committedValue().stream().map(Enum::name).sorted());
            case RegistrySetting<?> value -> encodeRegistryValue(value);
            case RegistryMultiSelectSetting<?> value -> encodeRegistryValues(value);
            case RangeSetting value -> encodeRange(value.committedValue());
            case KeybindSetting value -> encodeKeybind(value.committedValue());
        };
    }

    static Decoded<Runnable> decode(Setting<?> setting, JsonElement encoded) {
        return switch (setting) {
            case BooleanSetting value -> prepare(value, encoded, SettingsJsonCodec::readBoolean);
            case TextSetting value -> prepare(value, encoded, SettingsJsonCodec::readString);
            case ColorSetting value -> prepare(value, encoded, json -> Rgba.parseHex(readString(json)));
            case IntSetting value -> prepare(value, encoded, json -> readNumber(json).getAsBigDecimal().intValueExact());
            case LongSetting value -> prepare(value, encoded, json -> readNumber(json).getAsBigDecimal().longValueExact());
            case FloatSetting value -> prepare(value, encoded, json -> readNumber(json).getAsFloat());
            case DoubleSetting value -> prepare(value, encoded, json -> readNumber(json).getAsDouble());
            case EnumSetting<?> value -> decodeEnumValue(value, encoded);
            case EnumMultiSelectSetting<?> value -> decodeEnumValues(value, encoded);
            case RegistrySetting<?> value -> decodeRegistryValue(value, encoded);
            case RegistryMultiSelectSetting<?> value -> decodeRegistryValues(value, encoded);
            case RangeSetting value -> prepare(value, encoded, SettingsJsonCodec::readRange);
            case KeybindSetting value -> prepare(value, encoded, SettingsJsonCodec::readKeybind);
        };
    }

    private static JsonElement encodeKeybind(Keybind bind) {
        if (!bind.isBound()) {
            return JsonNull.INSTANCE;
        }
        final JsonObject encoded = new JsonObject();
        encoded.addProperty("key", bind.key().getName());
        encoded.add("modifiers", encodeNames(MODIFIERS.stream()
                .filter(modifier -> (bind.modifiers() & modifier.mask()) != 0)
                .map(Modifier::name)));
        return encoded;
    }

    static Decoded<Keybind> decodeKeybind(JsonElement encoded, Keybind fallback) {
        if (encoded == null) {
            return new Decoded<>(fallback, false);
        }
        try {
            return new Decoded<>(readKeybind(encoded), false);
        } catch (IllegalArgumentException invalid) {
            return new Decoded<>(fallback, true);
        }
    }

    private static Keybind readKeybind(JsonElement encoded) {
        if (encoded instanceof JsonNull) {
            return Keybind.UNBOUND;
        }
        JsonObject object = readObject(encoded);
        String name = readString(object.get("key"));
        if (!name.startsWith("key.keyboard.") && !name.startsWith("key.mouse.")) {
            throw new IllegalArgumentException("Invalid key name: " + name);
        }
        InputConstants.Key key = InputConstants.getKey(name);
        if (!key.getName().equals(name)) {
            throw new IllegalArgumentException("Invalid key name: " + name);
        }
        int mask = 0;
        for (Modifier modifier : readSet(object.get("modifiers"), SettingsJsonCodec::readModifier)) {
            mask |= modifier.mask();
        }
        return new Keybind(key, mask);
    }

    private static Modifier readModifier(JsonElement encoded) {
        String name = readString(encoded);
        for (Modifier modifier : MODIFIERS) {
            if (modifier.name().equals(name)) {
                return modifier;
            }
        }
        throw new IllegalArgumentException("Unknown modifier: " + name);
    }

    private static <T> Decoded<Runnable> prepare(Setting<T> setting, JsonElement encoded,
                                               Function<JsonElement, T> reader) {
        if (encoded == null) {
            return new Decoded<>(setting::reset, false);
        }
        try {
            T value = reader.apply(encoded);
            if (setting.isValid(value)) {
                return new Decoded<>(() -> {
                    try {
                        setting.set(value);
                    } catch (IllegalArgumentException invalid) {
                        setting.reset();
                    }
                }, false);
            }
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            // Use the declared default for malformed and out-of-range values.
        }
        return new Decoded<>(setting::reset, true);
    }

    private static JsonArray encodeNames(Stream<String> names) {
        JsonArray encoded = new JsonArray();
        names.forEach(encoded::add);
        return encoded;
    }

    private static <T> Set<T> readSet(JsonElement encoded, Function<JsonElement, T> reader) {
        if (!(encoded instanceof JsonArray array)) {
            throw new IllegalArgumentException("Expected an array");
        }
        Set<T> values = new HashSet<>();
        for (JsonElement element : array) {
            values.add(reader.apply(element));
        }
        return values;
    }

    private static <E extends Enum<E>> E readEnum(JsonElement encoded, List<E> choices) {
        String name = readString(encoded);
        for (E choice : choices) {
            if (choice.name().equals(name)) {
                return choice;
            }
        }
        throw new IllegalArgumentException("Unknown enum constant: " + name);
    }

    private static <E extends Enum<E>> Decoded<Runnable> decodeEnumValue(EnumSetting<E> setting, JsonElement encoded) {
        return prepare(setting, encoded, json -> readEnum(json, setting.choices()));
    }

    private static <E extends Enum<E>> Decoded<Runnable> decodeEnumValues(EnumMultiSelectSetting<E> setting,
                                                                        JsonElement encoded) {
        return prepare(setting, encoded, json -> readSet(json, entry -> readEnum(entry, setting.choices())));
    }

    private static <T> JsonPrimitive encodeRegistryValue(RegistrySetting<T> setting) {
        return new JsonPrimitive(setting.registry().getKey(setting.committedValue()).toString());
    }

    private static <T> JsonArray encodeRegistryValues(RegistryMultiSelectSetting<T> setting) {
        return encodeNames(setting.committedValue().stream()
                .map(value -> setting.registry().getKey(value).toString()).sorted());
    }

    private static <T> Decoded<Runnable> decodeRegistryValue(RegistrySetting<T> setting, JsonElement encoded) {
        return prepare(setting, encoded, json -> readRegistryValue(json, setting.registry()));
    }

    private static <T> Decoded<Runnable> decodeRegistryValues(RegistryMultiSelectSetting<T> setting,
                                                            JsonElement encoded) {
        return prepare(setting, encoded, json -> readSet(json, entry -> readRegistryValue(entry, setting.registry())));
    }

    private static <T> T readRegistryValue(JsonElement encoded, Registry<T> registry) {
        String name = readString(encoded);
        Identifier id = Identifier.tryParse(name);
        if (id == null || !id.toString().equals(name) || !registry.containsKey(id)) {
            throw new IllegalArgumentException("Unknown registry ID: " + name);
        }
        return registry.getValue(id);
    }

    private static JsonObject encodeRange(NumericRange range) {
        JsonObject encoded = new JsonObject();
        encoded.addProperty("min", range.min());
        encoded.addProperty("max", range.max());
        return encoded;
    }

    private static NumericRange readRange(JsonElement encoded) {
        JsonObject object = readObject(encoded);
        return new NumericRange(readNumber(object.get("min")).getAsDouble(), readNumber(object.get("max")).getAsDouble());
    }

    private static JsonObject readObject(JsonElement encoded) {
        if (encoded instanceof JsonObject object) {
            return object;
        }
        throw new IllegalArgumentException("Expected an object");
    }

    private static Boolean readBoolean(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isBoolean()) {
            return value.getAsBoolean();
        }
        throw new IllegalArgumentException("Expected a boolean");
    }

    private static String readString(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isString()) {
            return value.getAsString();
        }
        throw new IllegalArgumentException("Expected a string");
    }

    private static JsonPrimitive readNumber(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isNumber()) {
            return value;
        }
        throw new IllegalArgumentException("Expected a number");
    }

    record Decoded<T>(T value, boolean malformed) {
    }

    private record Modifier(String name, int mask) {
    }
}
