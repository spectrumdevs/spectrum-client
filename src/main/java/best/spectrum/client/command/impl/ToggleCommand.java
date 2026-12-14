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
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.util.List;

public final class ToggleCommand implements ClientCommand {
    @Override
    public String name() {
        return "toggle";
    }

    @Override
    public String description() {
        return "Toggle a " + SpectrumClient.CAPITALIZED_MOD_ID + " module.";
    }

    @Override
    public List<String> aliases() {
        return List.of("t");
    }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> command) {
        command.then(RequiredArgumentBuilder.<SuggestionContext, String>argument("module", StringArgumentType.word())
                .suggests((context, suggestions) -> SuggestionContext.suggest(
                        ModuleManager.getInstance().modules().stream().filter(Module::isToggleable).map(Module::id), suggestions))
                .executes(context -> {
                    String id = StringArgumentType.getString(context, "module");
                    ModuleManager modules = ModuleManager.getInstance();
                    Module module = modules.find(id).orElse(null);
                    if (module == null) {
                        ChatFormatter.error("Unknown module: " + id + ".");
                        return 0;
                    }
                    if (!module.isToggleable()) {
                        ChatFormatter.error("This module cannot be toggled!");
                        return 0;
                    }
                    try {
                        modules.toggle(module);
                    } catch (RuntimeException | Error failure) {
                        SpectrumClient.LOGGER.error("Failed to toggle module {} from a command", id, failure);
                        ChatFormatter.error("Could not toggle " + module.name() + ".");
                        return 0;
                    }
                    ConfigManager.getInstance().saveActiveAfterChange();
                    return 1;
                }));
    }
}
