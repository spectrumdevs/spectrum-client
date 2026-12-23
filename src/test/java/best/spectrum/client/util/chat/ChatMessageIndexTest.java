/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.chat;

import best.spectrum.client.util.chat.ChatMessageIndex.Location;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessage.Line;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ChatMessageIndexTest {
    private final ChatMessageIndex index = new ChatMessageIndex();

    @Test
    void movesAFreshToggleBelowInterveningServerMessages() {
        final GuiMessage on = message();
        final GuiMessage first = new GuiMessage(0, Component.literal("5.19 m/s"), null,
                GuiMessageSource.SYSTEM_SERVER, null);
        final GuiMessage second = new GuiMessage(0, Component.literal("0.00 m/s"), null,
                GuiMessageSource.SYSTEM_SERVER, null);
        final List<GuiMessage> history = new ArrayList<>(List.of(second, first, on));
        final List<Line> lines = new ArrayList<>(List.of(line(second), line(first), line(on)));
        index.track("clutch", on, 1, 1);

        assertEquals(new Location(2, 2, 1), index.remove("clutch", history, lines));
        final GuiMessage off = message();
        history.addFirst(off);
        lines.addFirst(line(off));
        index.track("clutch", off, history.size(), lines.size());

        assertEquals(new Location(0, 0, 1), index.find("clutch", history, lines));
        assertSame(off, history.getFirst());
        assertSame(off, lines.getFirst().parent());
        assertEquals(List.of(off, second, first), history);
        assertEquals(List.of(line(off), line(second), line(first)), lines);
    }

    @Test
    void identicalTextDoesNotGrantOwnershipAndRestoringChatRestoresTheBinding() {
        final GuiMessage first = message();
        final GuiMessage copy = message();
        index.track("first", first, 1, 1);
        index.rebuild(List.of(), List.of());
        assertNull(index.find("first", List.of(copy), List.of(line(copy))));

        final List<GuiMessage> history = List.of(copy, first);
        final List<Line> lines = List.of(line(copy), line(first));
        index.rebuild(history, lines);
        assertEquals(new Location(1, 1, 1), index.find("first", history, lines));
        index.evicted(first);
        index.lineEvicted();
        assertNull(index.find("first", List.of(copy), List.of(line(copy))));
    }

    @Test
    void removingAWrappedEntryOnlyShiftsNewerBindings() {
        final GuiMessage first = message();
        final GuiMessage second = message();
        final GuiMessage third = message();
        index.track("first", first, 1, 1);
        index.track("second", second, 2, 3);
        index.track("third", third, 3, 4);
        final List<GuiMessage> history = new ArrayList<>(List.of(third, second, first));
        final List<Line> lines = new ArrayList<>(List.of(line(third), line(second),
                new Line(second, FormattedCharSequence.EMPTY, false), line(first)));
        assertEquals(new Location(1, 1, 2), index.remove("second", history, lines));
        assertNull(index.remove("second", history, lines));
        assertEquals(new Location(0, 0, 1), index.find("third", history, lines));
        assertEquals(new Location(1, 1, 1), index.find("first", history, lines));
    }

    @Test
    void removingAnEntryWhoseLinesWereTrimmedPreservesTheDisplay() {
        final GuiMessage toggle = message();
        final GuiMessage newer = message();
        index.track("a", toggle, 1, 1);
        index.lineEvicted();
        final List<GuiMessage> history = new ArrayList<>(List.of(newer, toggle));
        final List<Line> lines = List.of(line(newer));
        assertEquals(new Location(1, -1, 0), index.remove("a", history, lines));
        assertSame(newer, history.getFirst());
        assertSame(newer, lines.getFirst().parent());
    }

    @Test
    void preservesTheScrollAnchorWhenAnUpdateMovesOrWraps() {
        final GuiMessage newest = message();
        final List<Line> lines = List.of(line(newest), new Line(newest, FormattedCharSequence.EMPTY, false),
                line(message()));
        assertEquals(12, new Location(1, 1, 2).scrollAfterMove(12, lines, newest));
        assertEquals(13, new Location(1, 1, 1).scrollAfterMove(12, lines, newest));
        assertEquals(14, new Location(15, 15, 1).scrollAfterMove(12, lines, newest));
    }

    @Test
    void findingABuriedMessageDoesNotReadUnrelatedHistory() {
        final GuiMessage message = message();
        index.track("key", message, 1, 1);
        final List<GuiMessage> history = new AbstractList<>() {
            @Override
            public int size() {
                return 1_000_000;
            }

            @Override
            public GuiMessage get(int i) {
                assertEquals(size() - 1, i);
                return message;
            }
        };
        assertEquals(new Location(history.size() - 1, history.size() - 1, 1),
                index.find("key", history, Collections.nCopies(history.size(), line(message))));
    }

    private static GuiMessage message() {
        return new GuiMessage(0, Component.literal("Same text"), null, GuiMessageSource.SYSTEM_CLIENT, null);
    }

    private static Line line(GuiMessage message) {
        return new Line(message, FormattedCharSequence.EMPTY, true);
    }
}
