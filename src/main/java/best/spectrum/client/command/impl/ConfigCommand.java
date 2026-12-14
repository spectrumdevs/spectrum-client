/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.command.impl;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.command.ClientCommand;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class ConfigCommand implements ClientCommand {
    @Override
    public String name() {
        return "config";
    }

    @Override
    public String description() {
        return "Manage saved " + SpectrumClient.CAPITALIZED_MOD_ID + " configs.";
    }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> command) {
        command.then(LiteralArgumentBuilder.<SuggestionContext>literal("save")
                .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("name", StringArgumentType.word())
                        .executes(context -> save(StringArgumentType.getString(context, "name")))));
        command.then(LiteralArgumentBuilder.<SuggestionContext>literal("load")
                .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("name", StringArgumentType.word())
                        .suggests((context, suggestions) -> suggestConfigs(suggestions))
                        .executes(context -> load(StringArgumentType.getString(context, "name")))));
        command.then(LiteralArgumentBuilder.<SuggestionContext>literal("list").executes(context -> list()));
        command.then(LiteralArgumentBuilder.<SuggestionContext>literal("remove")
                .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("name", StringArgumentType.word())
                        .suggests((context, suggestions) -> suggestConfigs(suggestions))
                        .executes(context -> remove(StringArgumentType.getString(context, "name")))));
    }

    private static int save(String name) {
        try {
            ConfigManager.getInstance().saveConfig(name);
        } catch (IllegalArgumentException invalid) {
            ChatFormatter.error(invalid.getMessage());
            return 0;
        } catch (IOException failure) {
            SpectrumClient.LOGGER.error("Could not save config {}", name, failure);
            ChatFormatter.error("Could not save config " + name + ".");
            return 0;
        }
        ChatFormatter.success("Saved config " + name + ".");
        return 1;
    }

    private static int load(String name) {
        ConfigManager.LoadResult result;
        try {
            result = ConfigManager.getInstance().loadConfig(name);
        } catch (IllegalArgumentException invalid) {
            ChatFormatter.error(invalid.getMessage());
            return 0;
        } catch (NoSuchFileException missing) {
            ChatFormatter.error("No config named " + name + ".");
            return 0;
        } catch (IOException failure) {
            SpectrumClient.LOGGER.error("Could not read config {}", name, failure);
            ChatFormatter.error("Could not read config " + name + ".");
            return 0;
        }
        ChatFormatter.success("Loaded config " + name + ".");
        for (String module : result.skippedTransitions()) {
            ChatFormatter.warning("Skipped state change for " + module + ".");
        }
        if (result.activeWriteFailure() != null) {
            SpectrumClient.LOGGER.warn("Failed to save the active config after loading {}", name, result.activeWriteFailure());
            ChatFormatter.warning("Save failed. Retrying on exit.");
        }
        return 1;
    }

    private static int list() {
        List<String> names;
        try {
            names = ConfigManager.getInstance().listConfigs();
        } catch (IOException failure) {
            SpectrumClient.LOGGER.error("Could not list configs", failure);
            ChatFormatter.error("Could not list configs.");
            return 0;
        }
        ChatFormatter.info(names.isEmpty() ? "No saved configs." : "Saved configs: " + String.join(", ", names));
        return names.size();
    }

    private static int remove(String name) {
        try {
            ConfigManager.getInstance().removeConfig(name);
        } catch (IllegalArgumentException invalid) {
            ChatFormatter.error(invalid.getMessage());
            return 0;
        } catch (NoSuchFileException missing) {
            ChatFormatter.error("No config named " + name + ".");
            return 0;
        } catch (IOException failure) {
            SpectrumClient.LOGGER.error("Could not remove config {}", name, failure);
            ChatFormatter.error("Could not remove config " + name + ".");
            return 0;
        }
        ChatFormatter.success("Removed config " + name + ".");
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestConfigs(SuggestionsBuilder suggestions) {
        try {
            for (String name : ConfigManager.getInstance().listConfigs()) {
                if (name.startsWith(suggestions.getRemainingLowerCase())) {
                    suggestions.suggest(name);
                }
            }
            return suggestions.buildFuture();
        } catch (IOException failure) {
            return Suggestions.empty();
        }
    }
}
