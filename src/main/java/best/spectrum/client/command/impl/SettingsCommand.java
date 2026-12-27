/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.command.impl;

import best.spectrum.client.command.ClientCommand;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.module.setting.LongSetting;
import best.spectrum.client.module.setting.NumericRange;
import best.spectrum.client.module.setting.RangeSetting;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.module.setting.RegistrySetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.ChatFormatter;
import best.spectrum.client.util.color.Rgba;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class SettingsCommand implements ClientCommand {
    @Override public String name() { return "settings"; }
    @Override public String description() { return "Change a module setting."; }
    @Override public List<String> aliases() { return List.of("setting", "set"); }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> command) {
        command.then(RequiredArgumentBuilder.<SuggestionContext, String>argument("module", StringArgumentType.word())
                .suggests((context, builder) -> SuggestionContext.suggest(
                        ModuleManager.getInstance().modules().stream().map(Module::id), builder))
                .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("setting", StringArgumentType.word())
                        .suggests((context, builder) -> SuggestionContext.suggest(groups(module(context.getArgument("module", String.class)))
                                .filter(SettingGroup::isVisible).flatMap(group -> group.settings().stream())
                                .filter(Setting::isVisible).map(Setting::id), builder))
                        .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("value", StringArgumentType.greedyString())
                                .suggests((context, builder) -> SuggestionContext.suggest(choices(setting(
                                        module(context.getArgument("module", String.class)), context.getArgument("setting", String.class))), builder))
                                .executes(context -> update(context.getArgument("module", String.class),
                                        context.getArgument("setting", String.class), context.getArgument("value", String.class))))));
    }

    private static Module module(String id) {
        return ModuleManager.getInstance().find(id).orElse(null);
    }

    private static Stream<SettingGroup> groups(Module module) {
        return module == null ? Stream.empty() : module.groups().stream();
    }

    private static Setting<?> setting(Module module, String id) {
        return groups(module).flatMap(group -> group.settings().stream())
                .filter(value -> value.id().equals(id)).findFirst().orElse(null);
    }

    private static int update(String moduleId, String settingId, String value) {
        Module module = module(moduleId);
        if (module == null) {
            ChatFormatter.error("Unknown module: " + moduleId + ".");
            return 0;
        }
        Setting<?> setting = setting(module, settingId);
        if (setting == null) {
            ChatFormatter.error("Unknown setting: " + settingId + ".");
            return 0;
        }
        if (setting instanceof KeybindSetting) {
            ChatFormatter.error("Keybind settings cannot be changed with this command, use the bind command instead.");
            return 0;
        }
        try {
            apply(setting, value);
        } catch (IllegalArgumentException invalid) {
            String format = setting instanceof ColorSetting ? " Expected #RRGGBBAA." : "";
            ChatFormatter.error("Invalid value for " + settingId + ": " + value + "." + format);
            return 0;
        }
        final String applied = setting instanceof DoubleSetting ? setting.get().toString() : value;
        ChatFormatter.success("Set " + module.name() + " " + setting.displayName() + " to " + applied + ".");
        ConfigManager.getInstance().saveAfterSettingChange(module, setting);
        return 1;
    }

    private static void apply(Setting<?> setting, String input) {
        switch (setting) {
            case BooleanSetting s -> {
                if (!input.equalsIgnoreCase("true") && !input.equalsIgnoreCase("false")) {
                    throw new IllegalArgumentException();
                }
                s.set(Boolean.parseBoolean(input));
            }
            case TextSetting s when s.hasChoices() -> s.set(s.choices().stream()
                    .filter(input.trim()::equalsIgnoreCase).findFirst().orElseThrow(IllegalArgumentException::new));
            case TextSetting s -> s.set(input);
            case ColorSetting s -> s.set(Rgba.parseHex(input.trim()));
            case IntSetting s -> s.set(Integer.parseInt(input));
            case LongSetting s -> s.set(Long.parseLong(input));
            case FloatSetting s -> s.set(Float.parseFloat(input));
            case DoubleSetting s -> s.set(Double.parseDouble(input));
            case RangeSetting s -> {
                String[] parts = input.split(",", -1);
                if (parts.length != 2) {
                    throw new IllegalArgumentException();
                }
                s.set(new NumericRange(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())));
            }
            case KeybindSetting s -> throw new IllegalArgumentException();
            case EnumSetting<?> s -> setEnum(s, input);
            case EnumMultiSelectSetting<?> s -> setEnums(s, input);
            case RegistrySetting<?> s -> setRegistry(s, input);
            case RegistryMultiSelectSetting<?> s -> setRegistries(s, input);
        }
    }

    private static <E extends Enum<E>> E enumValue(List<E> choices, String input) {
        final String choice = input.trim();
        return choices.stream().filter(value -> value.name().equalsIgnoreCase(choice)
                        || value.toString().equalsIgnoreCase(choice)).findFirst()
                .orElseThrow(IllegalArgumentException::new);
    }

    private static <E extends Enum<E>> void setEnum(EnumSetting<E> setting, String input) {
        setting.set(enumValue(setting.choices(), input));
    }

    private static <E extends Enum<E>> void setEnums(EnumMultiSelectSetting<E> setting, String input) {
        setting.set(parts(input).map(part -> enumValue(setting.choices(), part)).collect(Collectors.toSet()));
    }

    private static <T> T registryValue(Registry<T> registry, List<T> choices, String input) {
        Identifier id = Identifier.tryParse(input.trim());
        if (id == null) {
            throw new IllegalArgumentException();
        }
        return choices.stream().filter(value -> id.equals(registry.getKey(value))).findFirst()
                .orElseThrow(IllegalArgumentException::new);
    }

    private static <T> void setRegistry(RegistrySetting<T> setting, String input) {
        setting.set(registryValue(setting.registry(), setting.choices(), input));
    }

    private static <T> void setRegistries(RegistryMultiSelectSetting<T> setting, String input) {
        Set<T> values = parts(input).map(part -> registryValue(setting.registry(), setting.choices(), part)).collect(Collectors.toSet());
        setting.set(values);
    }

    private static Stream<String> parts(String input) {
        return input.trim().equals("[]") ? Stream.empty() : Arrays.stream(input.split(",", -1));
    }

    private static Stream<String> choices(Setting<?> setting) {
        if (setting instanceof BooleanSetting) return Stream.of("true", "false");
        if (setting instanceof TextSetting s) return s.choices().stream();
        if (setting instanceof ColorSetting s) return Stream.of(s.get().toHex());
        if (setting instanceof EnumSetting<?> s) return s.choices().stream().map(Enum::name);
        if (setting instanceof EnumMultiSelectSetting<?> s) return Stream.concat(Stream.of("[]"), s.choices().stream().map(Enum::name));
        if (setting instanceof RegistrySetting<?> s) return registryChoices(s);
        if (setting instanceof RegistryMultiSelectSetting<?> s) return Stream.concat(Stream.of("[]"), registryChoices(s));
        return Stream.empty();
    }

    private static <T> Stream<String> registryChoices(RegistrySetting<T> setting) {
        return setting.choices().stream().map(value -> setting.registry().getKey(value).toString());
    }

    private static <T> Stream<String> registryChoices(RegistryMultiSelectSetting<T> setting) {
        return setting.choices().stream().map(value -> setting.registry().getKey(value).toString());
    }
}
