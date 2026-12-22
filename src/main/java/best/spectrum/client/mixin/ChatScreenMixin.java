/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.command.CommandManager;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.apache.commons.lang3.StringUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatScreen.class)
abstract class ChatScreenMixin {
    @Shadow protected EditBox input;
    @Shadow private CommandSuggestions commandSuggestions;

    @Inject(method = "init", at = @At("RETURN"))
    private void spectrum$showRootSuggestions(CallbackInfo ci) {
        String value = input.getValue();
        if (value.length() == 1 && CommandManager.isLocal(value)) {
            commandSuggestions.showSuggestions(false);
        }
    }

    @WrapOperation(method = "keyPressed", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;keyPressed(Lnet/minecraft/client/input/KeyEvent;)Z"
    ))
    private boolean spectrum$updateAfterKeyMove(ChatScreen screen, KeyEvent event, Operation<Boolean> original) {
        int cursor = input.getCursorPosition();
        String value = input.getValue();
        boolean handled = original.call(screen, event);
        spectrum$updateAfterCursorMove(cursor, value);
        return handled;
    }

    @WrapOperation(method = "mouseClicked", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z"
    ))
    private boolean spectrum$updateAfterClickMove(ChatScreen screen, MouseButtonEvent event, boolean doubleClick,
                                                  Operation<Boolean> original) {
        int cursor = input.getCursorPosition();
        String value = input.getValue();
        boolean handled = original.call(screen, event, doubleClick);
        spectrum$updateAfterCursorMove(cursor, value);
        return handled;
    }

    @Unique
    private void spectrum$updateAfterCursorMove(int previousCursor, String previousValue) {
        // EditBox only notifies its responder when the text changes.
        if (previousCursor != input.getCursorPosition() && previousValue.equals(input.getValue())
                && CommandManager.isLocal(previousValue)) {
            commandSuggestions.updateCommandInfo();
        }
    }

    @WrapWithCondition(method = {"handleChatInput", "removed"}, require = 2, at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;addRecentChat(Ljava/lang/String;)V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/ChatComponent;saveAsDraft(Ljava/lang/String;)V")
    })
    private boolean spectrum$keepCredentialsOutOfHistory(ChatComponent chat, String message) {
        // Vanilla normalizes submitted commands but saves interrupted drafts verbatim.
        final String normalized = StringUtils.normalizeSpace(message);
        final String add = "proxy add ";
        return !CommandManager.isLocal(normalized) || !normalized.regionMatches(true, 1, add, 0, add.length());
    }

    @WrapOperation(method = "handleChatInput", at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;sendChat(Ljava/lang/String;)V"
    ))
    private void spectrum$submit(ClientPacketListener connection, String message, Operation<Void> original) {
        if (CommandManager.isLocal(message)) {
            CommandManager.execute(message, connection.getSuggestionsProvider());
        } else {
            original.call(connection, message);
        }
    }
}
