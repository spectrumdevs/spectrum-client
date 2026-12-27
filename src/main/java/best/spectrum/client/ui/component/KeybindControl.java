/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.input.BindCandidate;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.List;

public final class KeybindControl extends SettingControl {
    private static final String HINT = "Esc cancels · Del clears";
    private static final float HINT_HEIGHT = 13;
    private static final float HINT_SIZE = 10;
    private static final float MAX_BUTTON_WIDTH = 118;
    private static final float BUTTON_PADDING = 4;

    private final KeybindSetting value;
    private final Object highlight = new Object();
    private BindCandidate candidate;
    private float hintProgress;
    private Keybind lastBind;
    private String lastCaption;
    private String measuredCaption;
    private int fontRevision;
    private List<String> captionLines = List.of();
    private float rowHeight = ROW_HEIGHT;
    private float captionLine;
    private float buttonWidth;

    KeybindControl(KeybindSetting value) {
        super(value);
        this.value = value;
    }

    public boolean isCapturing() {
        return candidate != null;
    }

    public void beginCapture(Context context) {
        context.focus(this);
        candidate = new BindCandidate();
    }

    @Override
    public void sample(Context context) {
        hintProgress = context.animations().animate(this, candidate != null, Motion.REVEAL, 0);
        measureCaption();
    }

    @Override
    public float height() {
        return rowHeight + HINT_HEIGHT * hintProgress;
    }

    @Override
    public float focusY() {
        return y + rowHeight / 2;
    }

    @Override
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        float buttonX = paint.snap(x + width - Math.min(width, buttonWidth));
        float buttonWidth = paint.snap(x + width) - buttonX;
        float buttonHeight = paint.snap(rowHeight - (ROW_HEIGHT - CONTROL_HEIGHT));
        float buttonY = paint.snap(y + (rowHeight - buttonHeight) / 2);
        boolean hovered = hit(mouseX, mouseY, x, y, width, rowHeight);
        drawLabel(paint, value.displayName(), width - buttonWidth - 6, rowHeight);
        float border = context.animations().animate(highlight, hovered || context.focused(this), Motion.HOVER_COLOR);
        paint.rect(buttonX, buttonY, buttonWidth, buttonHeight, CONTROL);
        paint.outline(buttonX, buttonY, buttonWidth, buttonHeight, 0, Math.max(paint.pixel(), paint.snap(LINE)),
                candidate != null ? ACCENT : mix(BORDER, FOCUS, border));
        try (final GuiCanvas.Clip clip = paint.clip(buttonX + BUTTON_PADDING, buttonY,
                Math.max(0, buttonWidth - 2 * BUTTON_PADDING), buttonHeight)) {
            float baseline = buttonY + (buttonHeight - captionLines.size() * captionLine) / 2
                    + FontRenderer.baseline(TEXT_SIZE, FontRenderer.Weight.REGULAR, captionLine);
            for (String line : captionLines) {
                paint.text(line, buttonX + BUTTON_PADDING, baseline, TEXT_SIZE, FontRenderer.Weight.REGULAR, TEXT);
                baseline += captionLine;
            }
        }
        if (hintProgress > 0) {
            try (final GuiCanvas.Clip clip = paint.clip(x, y + rowHeight, width, HINT_HEIGHT * hintProgress)) {
                final String hint = candidate != null && candidate.conflict() != null ? candidate.conflict() : HINT;
                final float size = Math.min(HINT_SIZE, labelSize(hint, FontRenderer.Weight.REGULAR, width));
                paint.text(hint, x, y + rowHeight + FontRenderer.baseline(size, FontRenderer.Weight.REGULAR,
                        HINT_HEIGHT), size, FontRenderer.Weight.REGULAR, MUTED);
            }
        }
    }

    private void measureCaption() {
        String caption = caption();
        if (fontRevision == FontRenderer.revision() && caption.equals(measuredCaption)) return;
        fontRevision = FontRenderer.revision();
        measuredCaption = caption;
        buttonWidth = Math.min(MAX_BUTTON_WIDTH, textWidth(caption) + 2 * BUTTON_PADDING);
        float available = buttonWidth - 2 * BUTTON_PADDING + 0.01f;
        List<String> lines = new ArrayList<>();
        int start = 0;
        int end = 0;
        while (end < caption.length()) {
            int next = end + Character.charCount(caption.codePointAt(end));
            if (end > start && textWidth(caption.substring(start, next)) > available) {
                final int afterModifier = caption.lastIndexOf('+', end - 1) + 1;
                final int split = afterModifier > start ? afterModifier : end;
                lines.add(caption.substring(start, split));
                start = split;
                end = split;
                continue;
            }
            end = next;
        }
        lines.add(caption.substring(start));
        captionLines = List.copyOf(lines);
        captionLine = Math.max(14, FontRenderer.scaledSize(TEXT_SIZE) + 2);
        rowHeight = ROW_HEIGHT + (captionLines.size() - 1) * captionLine;
    }

    private static float textWidth(String caption) {
        return FontRenderer.width(caption, TEXT_SIZE, FontRenderer.Weight.REGULAR);
    }

    private String caption() {
        if (candidate != null) return "Press a key";
        final Keybind bind = value.get();
        if (!bind.equals(lastBind)) {
            lastBind = bind;
            lastCaption = bind.isBound() ? bind.label() : "Unbound";
        }
        return lastCaption;
    }

    @Override
    public boolean capturesMousePress(int button) {
        return candidate != null && BindCandidate.acceptsButton(button);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (capturesMousePress(button)) {
            final Key key = InputConstants.Type.MOUSE.getOrCreate(button);
            candidate.press(key, modifiers);
            complete(context, key);
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !hit(mouseX, mouseY, x, y, width, rowHeight)) return false;
        if (candidate == null) {
            beginCapture(context);
        } else {
            cancel(context);
        }
        return true;
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        final int key = event.key();
        if (candidate == null) {
            if (key != InputConstants.KEY_SPACE && key != InputConstants.KEY_RETURN
                    && key != InputConstants.KEY_NUMPADENTER) return false;
            if (!event.repeat()) {
                beginCapture(context);
            }
            return true;
        }
        if (key == InputConstants.KEY_TAB) {
            cancel(context);
            return false;
        }
        if (event.repeat()) return true;
        final Key input = InputConstants.getKey(event);
        candidate.press(input, event.modifiers());
        if (BindCandidate.isEditKey(key)) {
            complete(context, input);
        }
        return true;
    }

    @Override
    public boolean keyReleased(Context context, KeyEvent event) {
        if (candidate == null) return false;
        complete(context, InputConstants.getKey(event));
        return true;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        // Wait for key-up to leave capture so the key's separate text event stays in capture.
        return candidate != null;
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return candidate != null;
    }

    @Override
    public void blur(Context context) {
        cancel(context);
    }

    @Override
    public void cancel(Context context) {
        candidate = null;
    }

    private void complete(Context context, Key key) {
        switch (candidate.release(key)) {
            case WAITING, RESERVED -> {}
            case CANCELLED -> cancel(context);
            case ACCEPTED -> {
                final Keybind bind = candidate.bind();
                cancel(context);
                if (value.get().equals(bind) || !value.isValid(bind)) return;
                value.set(bind);
                context.commit();
            }
        }
    }
}
