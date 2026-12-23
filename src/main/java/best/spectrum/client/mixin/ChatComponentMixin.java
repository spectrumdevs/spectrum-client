/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.util.chat.ChatMessageIndex;
import best.spectrum.client.util.chat.ChatMessageIndex.Location;
import best.spectrum.client.util.chat.EditableChat;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessage.Line;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.function.Predicate;

@Mixin(ChatComponent.class)
abstract class ChatComponentMixin implements EditableChat {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private List<GuiMessage> allMessages;
    @Shadow @Final private List<Line> trimmedMessages;
    @Shadow private Predicate<GuiMessage> visibleMessageFilter;
    @Shadow private int chatScrollbarPos;
    @Shadow protected abstract void logChatMessage(GuiMessage message);
    @Shadow protected abstract void addMessageToDisplayQueue(GuiMessage message);
    @Shadow protected abstract void addMessageToQueue(GuiMessage message);
    @Shadow public abstract void scrollChat(int amount);

    @Unique private final ChatMessageIndex spectrum$index = new ChatMessageIndex();

    @Override
    public void spectrum$putMessage(Object key, Component contents) {
        final int now = minecraft.gui.hud.getGuiTicks();
        final GuiMessage message = new GuiMessage(now, contents, null, GuiMessageSource.SYSTEM_CLIENT,
                GuiMessageTag.systemSinglePlayer());
        if (!visibleMessageFilter.test(message)) return;
        logChatMessage(message);

        // Remove first so the update goes to the bottom without evicting an unrelated message.
        final int scroll = chatScrollbarPos;
        final Location old = spectrum$index.remove(key, allMessages, trimmedMessages);
        addMessageToDisplayQueue(message);
        addMessageToQueue(message);
        spectrum$index.track(key, message, allMessages.size(), trimmedMessages.size());
        if (old != null && scroll > 0) {
            // Vanilla clamps scrolling while adding lines, before the new queue size is known.
            scrollChat(old.scrollAfterMove(scroll, trimmedMessages, message) - chatScrollbarPos);
        }
    }

    @WrapOperation(method = {"addMessageToQueue", "addMessageToDisplayQueue"}, require = 2,
            at = @At(value = "INVOKE", target = "Ljava/util/List;removeLast()Ljava/lang/Object;"))
    private Object spectrum$evicted(List<?> queue, Operation<Object> original) {
        final Object removed = original.call(queue);
        if (removed instanceof GuiMessage message) {
            spectrum$index.evicted(message);
        } else {
            spectrum$index.lineEvicted();
        }
        return removed;
    }

    @Inject(method = {"clearMessages", "refreshTrimmedMessages"}, at = @At("RETURN"), require = 2)
    private void spectrum$rebuildIndex(CallbackInfo callback) {
        spectrum$index.rebuild(allMessages, trimmedMessages);
    }
}
