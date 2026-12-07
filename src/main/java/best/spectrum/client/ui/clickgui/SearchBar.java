/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.ui.component.SettingControl;
import best.spectrum.client.ui.component.TextBuffer;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

final class SearchBar extends SettingControl {
    private static final String LABEL = "Search";
    private static final String CLEAR = "Esc";
    private final TextBuffer query = new TextBuffer();
    private Rect bounds;
    private Rect clear;
    private Rect input;
    private float textSize;
    private float auxiliarySize;
    private float labelX;
    private float matchesX;
    private float outline;
    private String matches = "";
    private boolean clearFocused;

    SearchBar() {
        super(null);
    }

    String query() {
        return query.value();
    }

    void query(String value) {
        query.set(value);
    }

    void place(GuiViewport view, boolean filtering, int matchesCount) {
        float unit = 1 / view.boardScale();
        float textCss = Math.clamp(.0095f * view.width() * view.boardScale(), 12, 18);
        textSize = unit * textCss;
        auxiliarySize = textSize * .85f;
        outline = Math.max(view.pixel(), view.snap(unit));
        float padding = view.snap(.8f * textSize);
        float gap = view.snap(.75f * textSize);
        float bottom = view.snap(Math.max(42 * unit, view.height() * .06f));
        float width = view.snap(Math.min(30 * textSize, view.width() * .93f));
        float height = view.snap(2.6f * textSize + 4 * unit + 2 * outline);
        float x = view.snap((view.width() - width) / 2);
        float y = view.snap(view.height() - bottom - height);
        bounds = new Rect(x, y, width, height);
        labelX = x + padding + outline;
        float labelWidth = FontRenderer.width(LABEL, textSize, Weight.REGULAR);
        float buttonWidth = view.snap(FontRenderer.width(CLEAR, auxiliarySize, Weight.REGULAR) + 10 * unit);
        float buttonHeight = view.snap(auxiliarySize * 1.3f + 4 * unit);
        clear = new Rect(bounds.right() - padding - outline - buttonWidth,
                y + view.snap((height - buttonHeight) / 2), buttonWidth, buttonHeight);
        matches = filtering ? matchesCount + (matchesCount == 1 ? " match" : " matches") : "";
        float matchesWidth = FontRenderer.width(matches, auxiliarySize, Weight.REGULAR);
        matchesX = view.snap(clear.x() - gap - matchesWidth);
        float inputX = view.snap(labelX + labelWidth + gap);
        float inputWidth = view.snap(Math.max(0, matchesX - gap - inputX));
        input = new Rect(inputX, bounds.y(), inputWidth, bounds.height());
        layout(input.x(), input.y(), input.width());
        query.position(input.x(), input.y(), input.width(), input.height(), textSize);
    }

    Rect bounds() {
        return bounds;
    }

    Rect clear() {
        return clear;
    }

    void clearFocused(boolean focused) {
        clearFocused = focused;
    }

    @Override
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        paint.searchBackdrop(bounds.x(), bounds.y(), bounds.width(), bounds.height());
        paint.rect(bounds.x(), bounds.y(), bounds.width(), bounds.height(), 0x85163354);
        paint.outline(bounds.x(), bounds.y(), bounds.width(), bounds.height(), 0, outline, CategoryPanel.FRAME_COLOR);
        paint.text(LABEL, labelX, bounds.y() + FontRenderer.baseline(textSize, Weight.REGULAR, bounds.height()),
                textSize, Weight.REGULAR, CategoryPanel.INK);
        float baseline = bounds.y() + FontRenderer.baseline(auxiliarySize, Weight.REGULAR, bounds.height());
        if (!matches.isEmpty()) {
            paint.text(matches, matchesX, baseline, auxiliarySize, Weight.REGULAR, CategoryPanel.INK);
        }
        boolean clearing = clear.contains(mouseX, mouseY);
        paint.outline(clear.x(), clear.y(), clear.width(), clear.height(), 0, outline,
                clearing || clearFocused ? 0xffc1d9e8 : 0xff516471);
        float clearWidth = FontRenderer.width(CLEAR, auxiliarySize, Weight.REGULAR);
        paint.text(CLEAR, clear.x() + (clear.width() - clearWidth) / 2, baseline,
                auxiliarySize, Weight.REGULAR, CategoryPanel.INK);
        query.draw(paint, input.x(), input.y(), input.width(), input.height(), 0xfff0f5f8,
                context.focused(this), textSize);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        context.focus(this);
        query.placeCaret(mouseX, (modifiers & InputConstants.MOD_SHIFT) != 0);
        context.capture(this);
        return true;
    }

    @Override
    public boolean mouseReleased(Context context, float mouseX, float mouseY, int button, int modifiers) {
        context.releaseCapture(this);
        return true;
    }

    @Override
    public boolean mouseDragged(Context context, float mouseX, float mouseY, int button, int modifiers) {
        query.placeCaret(mouseX, true);
        return true;
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE && query.composing()) {
            query.clearPreedit();
            return true;
        }
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            return true;
        }
        return query.keyPressed(context, event);
    }

    @Override
    public boolean charTyped(Context context, String input) {
        return query.charTyped(input);
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return query.preedit(text, cursor, selectionLength);
    }

    @Override
    public ImeBounds imeBounds() {
        return input == null ? null : query.imeBounds();
    }

    @Override
    public void blur(Context context) {
        query.clearPreedit();
    }

    @Override
    public void cancel(Context context) {
        query.clearPreedit();
        context.releaseCapture(this);
    }
}
