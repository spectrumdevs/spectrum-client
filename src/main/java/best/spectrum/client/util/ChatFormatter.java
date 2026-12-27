/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.chat.EditableChat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

public final class ChatFormatter {
    private record Toggle(String moduleId) {}

    private ChatFormatter() {
    }

    public static void info(String message) {
        send(message, ChatFormatting.GRAY);
    }

    public static void warning(String message) {
        send(message, ChatFormatting.YELLOW);
    }

    public static void success(String message) {
        send(message, ChatFormatting.GREEN);
    }

    public static void error(String message) {
        send(message, ChatFormatting.RED);
    }

    public static void moduleToggle(Module module) {
        final boolean enabled = module.isEnabled();
        send(new Toggle(module.id()), Component.empty()
                .append(Component.literal("Toggled ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(module.name()).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(enabled ? "ON" : "OFF")
                        .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
    }

    private static void send(String message, ChatFormatting color) {
        send(null, Component.literal(message).withStyle(color));
    }

    private static void send(@Nullable Object key, Component message) {
        final Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return;
        }
        client.execute(() -> {
            if (client.gui == null) return;
            final ChatComponent chat = client.gui.hud.getChat();
            final Component formatted = Component.empty()
                    .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(SpectrumClient.CAPITALIZED_MOD_ID).withStyle(ChatFormatting.AQUA))
                    .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(message);
            if (key == null) {
                chat.addClientSystemMessage(formatted);
            } else {
                ((EditableChat) chat).spectrum$putMessage(key, formatted);
            }
        });
    }
}
