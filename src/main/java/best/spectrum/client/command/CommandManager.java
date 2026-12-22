/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.command;

import best.spectrum.client.command.impl.BindCommand;
import best.spectrum.client.command.impl.ConfigCommand;
import best.spectrum.client.command.impl.ProxyCommand;
import best.spectrum.client.command.impl.SettingsCommand;
import best.spectrum.client.command.impl.ToggleCommand;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.mixin.SuggestionBoxInvoker;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class CommandManager {
    private static final List<ClientCommand> COMMANDS = List.of(
            new ToggleCommand(),
            new ConfigCommand(),
            new ProxyCommand(),
            new SettingsCommand(),
            new BindCommand()
    );
    private static final CommandDispatcher<SuggestionContext> DISPATCHER = new CommandDispatcher<>();
    private static SuggestionBox suggestionBox;

    private CommandManager() {
    }

    public static void init() {
        if (suggestionBox != null) {
            return;
        }
        for (ClientCommand command : COMMANDS) {
            LiteralArgumentBuilder<SuggestionContext> builder = LiteralArgumentBuilder.literal(command.name());
            command.build(builder);
            LiteralCommandNode<SuggestionContext> canonical = builder.build();
            Component tooltip = Component.literal(command.description());
            register(command.name(), canonical, tooltip);
            for (String alias : command.aliases()) {
                register(alias, canonical, tooltip);
            }
        }
        suggestionBox = SuggestionBoxInvoker.spectrum$create(DISPATCHER);
    }

    private static void register(String name, LiteralCommandNode<SuggestionContext> canonical, Component tooltip) {
        if (DISPATCHER.getRoot().getChild(name) != null) {
            throw new IllegalArgumentException("Duplicate client command name or alias: " + name);
        }
        DISPATCHER.getRoot().addChild(new DescribedLiteral(name, canonical, tooltip));
    }

    public static boolean isLocal(String input) {
        return !input.isEmpty() && input.charAt(0) == ConfigManager.getInstance().prefix();
    }

    public static SuggestionBox suggestionBox() {
        return suggestionBox;
    }

    public static void execute(String input, SuggestionContext source) {
        StringReader reader = new StringReader(input);
        reader.skip();
        ParseResults<SuggestionContext> parsed = DISPATCHER.parse(reader, source);
        try {
            DISPATCHER.execute(parsed);
        } catch (CommandSyntaxException ignored) {
            showUsage(input, parsed, source);
        }
    }

    private static void showUsage(String input, ParseResults<SuggestionContext> parsed, SuggestionContext source) {
        ParsedCommandNode<SuggestionContext> command = null;
        for (ParsedCommandNode<SuggestionContext> node : parsed.getContext().getNodes()) {
            if (node.getNode() instanceof LiteralCommandNode<?>) {
                command = node;
            }
        }
        if (command == null) {
            ChatFormatter.error(input.length() == 1 ? "Enter a command." : "Unknown command.");
            return;
        }
        String invocation = input.substring(0, command.getRange().getEnd());
        String arguments = String.join(" | ", DISPATCHER.getAllUsage(command.getNode(), source, true));
        ChatFormatter.error("Usage: " + (arguments.isEmpty() ? invocation : invocation + " " + arguments));
    }

    private static final class DescribedLiteral extends LiteralCommandNode<SuggestionContext> {
        private final Component tooltip;

        private DescribedLiteral(String name, LiteralCommandNode<SuggestionContext> canonical, Component tooltip) {
            super(name, canonical.getCommand(), canonical.getRequirement(), canonical.getRedirect(),
                    canonical.getRedirectModifier(), canonical.isFork());
            this.tooltip = tooltip;
            canonical.getChildren().forEach(this::addChild);
        }

        @Override
        public CompletableFuture<Suggestions> listSuggestions(CommandContext<SuggestionContext> context, SuggestionsBuilder builder) {
            if (getLiteral().startsWith(builder.getRemainingLowerCase())) {
                builder.suggest(getLiteral(), tooltip);
            }
            return builder.buildFuture();
        }
    }
}
