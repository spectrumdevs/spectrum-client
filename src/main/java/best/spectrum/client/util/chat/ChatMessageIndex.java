/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.chat;

import com.google.common.collect.MapMaker;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessage.Line;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Indices count from the oldest end, so prepending ordinary chat never shifts a tracked position. */
public final class ChatMessageIndex {
    // Weak identity keys let a saved chat state restore its bindings without retaining discarded messages.
    private final Map<GuiMessage, Object> keys = new MapMaker().weakKeys().makeMap();
    private final LinkedHashMap<Object, Position> positions = new LinkedHashMap<>();
    private long removedMessages;
    private long removedLines;

    private static final class Position {
        private long message;
        private long line;

        private Position(long message, long line) {
            this.message = message;
            this.line = line;
        }
    }

    public record Location(int message, int line, int count) {
        public int scrollAfterMove(int scroll, List<Line> lines, GuiMessage newest) {
            final int removedBelow = Math.clamp(scroll - line, 0, count);
            return scroll - removedBelow + countLines(lines, 0, newest);
        }
    }

    public void track(Object key, GuiMessage message, int historySize, int lineCount) {
        keys.put(message, key);
        positions.put(key, new Position(removedMessages + historySize, removedLines + lineCount));
    }

    @Nullable Location find(Object key, List<GuiMessage> history, List<Line> lines) {
        final Position position = positions.get(key);
        if (position == null) return null;
        final int index = (int) (removedMessages + history.size() - position.message);
        if (index < 0 || index >= history.size()) return null;
        final GuiMessage message = history.get(index);
        if (!key.equals(keys.get(message))) return null;

        final int first = (int) (removedLines + lines.size() - position.line);
        final int count = countLines(lines, first, message);
        return new Location(index, count == 0 ? -1 : first, count);
    }

    private static int countLines(List<Line> lines, int first, GuiMessage message) {
        if (first < 0) return 0;
        int end = first;
        while (end < lines.size() && lines.get(end).parent() == message) {
            end++;
        }
        return end - first;
    }

    public @Nullable Location remove(Object key, List<GuiMessage> history, List<Line> lines) {
        final Location old = find(key, history, lines);
        if (old == null) return null;
        history.remove(old.message());
        if (old.count() > 0) {
            lines.subList(old.line(), old.line() + old.count()).clear();
        }

        // Only newer keyed messages shift relative to the oldest end.
        for (final Map.Entry<Object, Position> entry : positions.reversed().entrySet()) {
            if (entry.getKey().equals(key)) break;
            final Position position = entry.getValue();
            position.message--;
            position.line -= old.count();
        }
        positions.remove(key);
        return old;
    }

    public void evicted(GuiMessage message) {
        removedMessages++;
        final Object key = keys.get(message);
        if (key != null) {
            positions.remove(key);
        }
    }

    public void lineEvicted() {
        removedLines++;
    }

    /** Called only when Minecraft itself rebuilds or clears chat. */
    public void rebuild(List<GuiMessage> history, List<Line> lines) {
        positions.clear();
        removedMessages = 0;
        removedLines = 0;
        if (keys.isEmpty()) return;
        for (int i = history.size() - 1; i >= 0; i--) {
            final Object key = keys.get(history.get(i));
            if (key != null) {
                positions.put(key, new Position(history.size() - i, 0));
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            final Line line = lines.get(i);
            if (!line.endOfEntry()) continue;
            final Position position = positions.get(keys.get(line.parent()));
            if (position != null) {
                position.line = lines.size() - i;
            }
        }
    }
}
