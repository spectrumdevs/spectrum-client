/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;

import java.text.BreakIterator;
import java.util.Locale;
import java.util.regex.Pattern;

public final class TextBuffer {
    private static final Pattern SEARCH_SEPARATORS = Pattern.compile("[\\s_-]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final int SELECTION = 0xff416785;
    private static final int PREEDIT = 0xff96c6e8;
    private static final long BLINK_NANOS = 500_000_000;

    private final BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
    private String value = "";
    private int anchor;
    private int caret;
    private String composition = "";
    private int compositionCaret;
    private int compositionSelection;
    private long blinkStart = System.nanoTime();
    private float scroll;
    private float x;
    private float y;
    private float width;
    private float height;
    private float size = SettingControl.TEXT_SIZE;
    private boolean rightAligned;

    public static String searchKey(String value) {
        return SEARCH_SEPARATORS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    public String value() {
        return value;
    }

    public void set(String value) {
        this.value = value;
        characters.setText(value);
        anchor = caret = value.length();
        scroll = 0;
        clearPreedit();
        restartBlink();
    }

    public void selectAll() {
        clearPreedit();
        anchor = 0;
        caret = value.length();
        restartBlink();
    }

    public boolean composing() {
        return !composition.isEmpty();
    }

    public void clearPreedit() {
        composition = "";
        compositionCaret = compositionSelection = 0;
    }

    public boolean preedit(String text, int cursor, int selectionLength) {
        if (text == null || text.isEmpty()) {
            clearPreedit();
        } else {
            composition = text;
            compositionCaret = characterBoundary(text, Math.clamp(cursor, 0, text.length()));
            compositionSelection = characterBoundary(text,
                    compositionCaret + Math.clamp(selectionLength, 0, text.length() - compositionCaret))
                    - compositionCaret;
        }
        restartBlink();
        return true;
    }

    public boolean charTyped(String input) {
        insert(input);
        return true;
    }

    public void placeCaret(float mouseX, boolean extendSelection) {
        clearPreedit();
        scrollToCaret();
        float target = mouseX - origin(value, true);
        int previous = characters.first();
        float previousWidth = 0;
        for (int next = characters.next(); next != BreakIterator.DONE; next = characters.next()) {
            float nextWidth = measure(value.substring(previous, next)) + previousWidth;
            if (target < (previousWidth + nextWidth) / 2) {
                moveTo(previous, extendSelection);
                return;
            }
            previous = next;
            previousWidth = nextWidth;
        }
        moveTo(value.length(), extendSelection);
    }

    public boolean keyPressed(SettingControl.Context context, KeyEvent event) {
        if (composing()) return false;
        if (event.isSelectAll()) {
            selectAll();
            return true;
        }
        if (event.isCopy() || event.isCut()) {
            copy(context, event.isCut());
            return true;
        }
        if (event.isPaste()) {
            insert(context.clipboard());
            return true;
        }

        final boolean extend = event.hasShiftDown();
        final boolean word = InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY ? event.hasAltDown() : event.hasControlDown();
        switch (event.key()) {
            case InputConstants.KEY_HOME -> moveTo(0, extend);
            case InputConstants.KEY_END -> moveTo(value.length(), extend);
            case InputConstants.KEY_LEFT -> moveTo(direction(false, extend, word), extend);
            case InputConstants.KEY_RIGHT -> moveTo(direction(true, extend, word), extend);
            case InputConstants.KEY_BACKSPACE -> delete(false, word);
            case InputConstants.KEY_DELETE -> delete(true, word);
            default -> { return false; }
        }
        return true;
    }

    private int direction(boolean forward, boolean extend, boolean word) {
        if (!extend && anchor != caret && !word) {
            return forward ? selectionEnd() : selectionStart();
        }
        return word ? wordBoundary(forward) : adjacent(caret, forward);
    }

    private int wordBoundary(boolean forward) {
        int index = caret;
        if (forward) {
            while (index < value.length() && !Character.isWhitespace(value.codePointAt(index))) {
                index = adjacent(index, true);
            }
            while (index < value.length() && Character.isWhitespace(value.codePointAt(index))) {
                index = adjacent(index, true);
            }
        } else {
            while (index > 0 && Character.isWhitespace(value.codePointBefore(index))) {
                index = adjacent(index, false);
            }
            while (index > 0 && !Character.isWhitespace(value.codePointBefore(index))) {
                index = adjacent(index, false);
            }
        }
        return index;
    }

    private int adjacent(int position, boolean forward) {
        // On Java 25, preceding(length) can return DONE when the iterator is already at the end.
        if (!forward && position > 0 && position == value.length()) {
            characters.last();
            return characters.previous();
        }
        final int boundary = forward ? characters.following(position) : characters.preceding(position);
        return boundary == BreakIterator.DONE ? position : boundary;
    }

    private void copy(SettingControl.Context context, boolean cut) {
        if (anchor == caret) return;
        context.clipboard(value.substring(selectionStart(), selectionEnd()));
        if (cut) {
            replaceSelection("");
        }
    }

    private void delete(boolean forward, boolean word) {
        if (caret == anchor) {
            anchor = word ? wordBoundary(forward) : adjacent(caret, forward);
        }
        replaceSelection("");
    }

    private void insert(String input) {
        clearPreedit();
        if (input == null || input.isEmpty()) return;
        final StringBuilder singleLine = new StringBuilder(input.length());
        input.codePoints().filter(code -> !Character.isISOControl(code)
                        && code != 0x2028 && code != 0x2029)
                .forEach(singleLine::appendCodePoint);
        if (!singleLine.isEmpty()) {
            replaceSelection(singleLine.toString());
        }
    }

    private void replaceSelection(String replacement) {
        int start = selectionStart();
        value = value.substring(0, start) + replacement + value.substring(selectionEnd());
        characters.setText(value);
        int next = start + replacement.length();
        if (!characters.isBoundary(next)) {
            next = adjacent(next, true);
        }
        moveTo(next, false);
    }

    private int selectionStart() {
        return Math.min(caret, anchor);
    }

    private int selectionEnd() {
        return Math.max(caret, anchor);
    }

    private void moveTo(int next, boolean extendSelection) {
        caret = next;
        if (!extendSelection) {
            anchor = caret;
        }
        restartBlink();
    }

    public void position(float x, float y, float width, float height) {
        position(x, y, width, height, SettingControl.TEXT_SIZE);
    }

    public void position(float x, float y, float width, float height, float size) {
        position(x, y, width, height, size, false);
    }

    void position(float x, float y, float width, float height, float size, boolean rightAligned) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0, width);
        this.height = height;
        this.size = size;
        this.rightAligned = rightAligned;
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height, int color, boolean focused) {
        draw(paint, x, y, width, height, color, focused, SettingControl.TEXT_SIZE);
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height,
                     int color, boolean focused, float size) {
        draw(paint, x, y, width, height, color, focused, size, false);
    }

    void draw(GuiCanvas paint, float x, float y, float width, float height,
              int color, boolean focused, float size, boolean rightAligned) {
        position(x, y, width, height, size, rightAligned);
        if (width <= 0 || height <= 0) return;
        boolean showPreedit = focused && composing();
        int start = selectionStart();
        String displayed = showPreedit
                ? value.substring(0, start) + composition + value.substring(selectionEnd())
                : value;
        int displayedCaret = showPreedit ? start + compositionCaret : caret;
        if (focused) {
            scrollToCaret(displayed, displayedCaret);
        }
        float left = origin(displayed, focused);
        float textHeight = FontRenderer.scaledSize(size);
        float textTop = y + (height - textHeight) / 2;
        float baseline = y + FontRenderer.baseline(size, FontRenderer.Weight.REGULAR, height);
        try (final GuiCanvas.Clip clip = paint.clip(x, y, width, height)) {
            if (showPreedit) {
                float begin = left + measure(displayed.substring(0, start));
                float end = left + measure(displayed.substring(0, start + composition.length()));
                paint.rect(begin, textTop + textHeight, end - begin, paint.pixel(), PREEDIT);
                if (compositionSelection > 0) {
                    highlight(paint, displayed, left, textTop, displayedCaret,
                            displayedCaret + compositionSelection);
                }
            } else if (focused && start != selectionEnd()) {
                highlight(paint, displayed, left, textTop, start, selectionEnd());
            }
            paint.text(displayed, left, baseline, size, FontRenderer.Weight.REGULAR, color);
            if (focused && (showPreedit || (System.nanoTime() - blinkStart) / BLINK_NANOS % 2 == 0)) {
                float caretX = left + measure(displayed.substring(0, displayedCaret));
                paint.rect(caretX, textTop, paint.pixel(), textHeight, color);
            }
        }
    }

    private void highlight(GuiCanvas paint, String displayed, float left, float top, int start, int end) {
        float begin = left + measure(displayed.substring(0, start));
        float finish = left + measure(displayed.substring(0, end));
        paint.rect(begin, top, finish - begin, FontRenderer.scaledSize(size), SELECTION);
    }

    public SettingControl.ImeBounds imeBounds() {
        return new SettingControl.ImeBounds(x, y, width, height);
    }

    private void scrollToCaret() {
        scrollToCaret(value, caret);
    }

    private void scrollToCaret(String text, int cursor) {
        float caretPosition = measure(text.substring(0, cursor));
        float visibleWidth = Math.max(0, width - 1);
        scroll = Math.clamp(scroll, Math.max(0, caretPosition - visibleWidth), caretPosition);
        scroll = Math.min(scroll, Math.max(0, measure(text) - visibleWidth));
    }

    private float origin(String text, boolean focused) {
        float alignment = rightAligned ? Math.max(0, width - measure(text) - (focused ? 1 : 0)) : 0;
        return x + alignment - (focused ? scroll : 0);
    }

    private float measure(String text) {
        return FontRenderer.width(text, size, FontRenderer.Weight.REGULAR);
    }

    private void restartBlink() {
        blinkStart = System.nanoTime();
    }

    private static int characterBoundary(String text, int index) {
        if (index > 0 && index < text.length() && Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index - 1;
        }
        return index;
    }
}
