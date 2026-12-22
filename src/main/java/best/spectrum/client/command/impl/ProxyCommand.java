/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.command.impl;

import best.spectrum.client.command.ClientCommand;
import best.spectrum.client.config.ProxyManager;
import best.spectrum.client.proxy.SavedProxy;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.io.IOException;
import java.util.List;

public final class ProxyCommand implements ClientCommand {
    @Override
    public String name() {
        return "proxy";
    }

    @Override
    public String description() {
        return "Manage proxies for new multiplayer connections.";
    }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> command) {
        command.executes(context -> execute("list", ""));
        for (final String action : List.of("list", "current", "disable", "refresh")) {
            command.then(LiteralArgumentBuilder.<SuggestionContext>literal(action)
                    .executes(context -> execute(action, "")));
        }
        for (final String action : List.of("use", "remove")) {
            command.then(LiteralArgumentBuilder.<SuggestionContext>literal(action)
                    .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("proxy", StringArgumentType.greedyString())
                            .suggests((context, builder) -> SuggestionContext.suggest(
                                    ProxyManager.getInstance().proxies().stream().map(SavedProxy::name), builder))
                            .executes(context -> execute(action, StringArgumentType.getString(context, "proxy")))));
        }
        command.then(LiteralArgumentBuilder.<SuggestionContext>literal("add")
                .executes(context -> execute("add", ""))
                .then(RequiredArgumentBuilder.<SuggestionContext, String>argument("details", StringArgumentType.greedyString())
                        .executes(context -> execute("add", StringArgumentType.getString(context, "details")))));
    }

    private static int execute(String action, String argument) {
        final ProxyManager manager = ProxyManager.getInstance();
        if (manager.unavailable()) {
            ChatFormatter.error("Could not read proxies.json. Check the file.");
            return 0;
        }
        final SavedProxy active = manager.active();
        final List<SavedProxy> saved = manager.proxies();
        try {
            switch (action) {
                case "list" -> {
                    if (saved.isEmpty()) {
                        ChatFormatter.info("No saved proxies.");
                    }
                    for (final SavedProxy proxy : saved) {
                        ChatFormatter.info(describe(proxy) + (proxy.equals(active) ? " (active)" : ""));
                    }
                }
                case "current" -> ChatFormatter.info(active == null ? "No active proxy." : describe(active));
                case "add" -> {
                    final String[] fields = argument.split(" ");
                    if (fields.length < 2 || fields.length > 4) {
                        ChatFormatter.error("Expected proxy add <name> <host:port> [username] [password].");
                        return 0;
                    }
                    manager.save(null, new SavedProxy(fields[0], fields[1], fields.length > 2 ? fields[2] : "",
                            fields.length > 3 ? fields[3] : "", SavedProxy.Type.AUTO, null));
                    ChatFormatter.success("Proxy saved.");
                }
                case "remove" -> {
                    manager.remove(find(saved, argument));
                    ChatFormatter.success("Proxy removed.");
                }
                case "disable" -> {
                    manager.disable();
                    ChatFormatter.success("Proxy disabled for new connections.");
                }
                case "use" -> connect(manager, find(saved, argument), false);
                case "refresh" -> {
                    if (active == null || !active.sticky()) {
                        ChatFormatter.error("Choose a sticky proxy before refreshing its IP.");
                        return 0;
                    }
                    connect(manager, active, true);
                }
            }
            return 1;
        } catch (IllegalArgumentException invalid) {
            ChatFormatter.error(invalid.getMessage());
        } catch (IOException failure) {
            ChatFormatter.error("Could not save proxies.json.");
        }
        return 0;
    }

    private static String describe(SavedProxy proxy) {
        return proxy.name() + " @ " + proxy.address() + " [" + proxy.lastKnownType()
                + (proxy.sticky() ? ", sticky" : "") + "]";
    }

    private static SavedProxy find(List<SavedProxy> saved, String lookup) {
        for (final SavedProxy proxy : saved) {
            if (proxy.name().equalsIgnoreCase(lookup)) return proxy;
        }
        final List<SavedProxy> matches = saved.stream().filter(proxy -> proxy.address().equalsIgnoreCase(lookup)).toList();
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("Unknown proxy.");
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("Several proxies share that address. Use the proxy name.");
        }
        return matches.getFirst();
    }

    private static void connect(ProxyManager manager, SavedProxy proxy, boolean refresh) {
        ChatFormatter.info(refresh ? "Refreshing proxy session..." : "Activating proxy...");
        Thread.startVirtualThread(() -> {
            try {
                if (refresh) {
                    manager.refresh(proxy);
                } else {
                    manager.activate(proxy);
                }
                ChatFormatter.success("New connections will use " + proxy.name() + ".");
            } catch (IllegalArgumentException invalid) {
                ChatFormatter.error(invalid.getMessage());
            } catch (IOException failure) {
                ChatFormatter.error("Could not activate the proxy. Check the proxy settings.");
            }
        });
    }
}
