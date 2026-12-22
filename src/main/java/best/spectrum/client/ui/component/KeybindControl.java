/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mojang.blaze3d.platform.InputConstants.MOD_ALT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SUPER;

final class KeybindControl extends SettingControl {
    private static final String HINT = "Esc cancels · Del clears";
    private static final float HINT_HEIGHT = 13;
    private static final float HINT_SIZE = 10;
    private static final float MAX_BUTTON_WIDTH = 106;
    private static final float BUTTON_PADDING = 4;
    private static final float CAPTION_LINE = 14;
    private static final int MODIFIERS = MOD_CONTROL | MOD_ALT | MOD_SHIFT | MOD_SUPER;
    private static final int NONE = -1;

    private final KeybindSetting value;
    private final Object highlight = new Object();
    private boolean listening;
    private int candidate = NONE;
    private int candidateModifiers;
    private int modifierKey = NONE;
    private float hintProgress;
    private Keybind lastBind;
    private String lastCaption;
    private String measuredCaption;
    private List<String> captionLines = List.of();
    private float rowHeight = ROW_HEIGHT;
    private float buttonWidth;

    KeybindControl(KeybindSetting value) {
        super(value);
        this.value = value;
    }

    @Override
    public void sample(Context context) {
        hintProgress = context.animations().animate(this, listening, Motion.REVEAL, 0);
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
                listening ? ACCENT : mix(BORDER, FOCUS, border));
        try (final GuiCanvas.Clip clip = paint.clip(buttonX + BUTTON_PADDING, buttonY,
                Math.max(0, buttonWidth - 2 * BUTTON_PADDING), buttonHeight)) {
            float baseline = buttonY + (buttonHeight - captionLines.size() * CAPTION_LINE) / 2
                    + FontRenderer.baseline(TEXT_SIZE, FontRenderer.Weight.REGULAR, CAPTION_LINE);
            for (String line : captionLines) {
                paint.text(line, buttonX + BUTTON_PADDING, baseline, TEXT_SIZE, FontRenderer.Weight.REGULAR, TEXT);
                baseline += CAPTION_LINE;
            }
        }
        if (hintProgress > 0) {
            try (final GuiCanvas.Clip clip = paint.clip(x, y + rowHeight, width, HINT_HEIGHT * hintProgress)) {
                paint.text(HINT, x, y + rowHeight + FontRenderer.baseline(HINT_SIZE, FontRenderer.Weight.REGULAR,
                        HINT_HEIGHT), HINT_SIZE, FontRenderer.Weight.REGULAR, MUTED);
            }
        }
    }

    private void measureCaption() {
        String caption = caption();
        if (caption.equals(measuredCaption)) return;
        measuredCaption = caption;
        buttonWidth = Math.min(MAX_BUTTON_WIDTH, textWidth(caption) + 2 * BUTTON_PADDING);
        float available = buttonWidth - 2 * BUTTON_PADDING + 0.01f;
        List<String> lines = new ArrayList<>();
        int start = 0;
        int end = 0;
        while (end < caption.length()) {
            int next = end + Character.charCount(caption.codePointAt(end));
            if (end > start && textWidth(caption.substring(start, next)) > available) {
                lines.add(caption.substring(start, end));
                start = end;
            }
            end = next;
        }
        lines.add(caption.substring(start));
        captionLines = List.copyOf(lines);
        rowHeight = ROW_HEIGHT + (captionLines.size() - 1) * CAPTION_LINE;
    }

    private static float textWidth(String caption) {
        return FontRenderer.width(caption, TEXT_SIZE, FontRenderer.Weight.REGULAR);
    }

    private String caption() {
        if (listening) return "Press a key";
        Keybind bind = value.get();
        if (!bind.equals(lastBind)) {
            lastBind = bind;
            lastCaption = bind.isBound() ? "[" + describe(bind) + "]" : "Unbound";
        }
        return lastCaption;
    }

    private static String describe(Keybind bind) {
        List<String> keys = new ArrayList<>();
        if ((bind.modifiers() & MOD_CONTROL) != 0) {
            keys.add("CTRL");
        }
        if ((bind.modifiers() & MOD_ALT) != 0) {
            keys.add("ALT");
        }
        if ((bind.modifiers() & MOD_SHIFT) != 0) {
            keys.add("SHIFT");
        }
        if ((bind.modifiers() & MOD_SUPER) != 0) {
            keys.add("SUPER");
        }
        keys.add(bind.key().getDisplayName().getString().toUpperCase(Locale.ROOT));
        return String.join("+", keys);
    }

    @Override
    public boolean capturesMousePress(int button) {
        return listening && button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT;
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (capturesMousePress(button)) {
            finish(context, new Keybind(InputConstants.Type.MOUSE.getOrCreate(button), modifiers & MODIFIERS));
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !hit(mouseX, mouseY, x, y, width, rowHeight)) return false;
        context.focus(this);
        if (listening) {
            cancel(context);
        } else {
            listening = true;
        }
        return true;
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        final int key = event.key();
        if (!listening) {
            if (key != InputConstants.KEY_SPACE && key != InputConstants.KEY_RETURN
                    && key != InputConstants.KEY_NUMPADENTER) return false;
            if (!event.repeat()) {
                listening = true;
            }
            return true;
        }
        if (key == InputConstants.KEY_TAB) {
            cancel(context);
            return false;
        }
        if (event.repeat()) return true;
        switch (key) {
            case InputConstants.KEY_ESCAPE -> cancel(context);
            case InputConstants.KEY_BACKSPACE, InputConstants.KEY_DELETE -> finish(context, Keybind.UNBOUND);
            default -> {
                if (candidate == NONE) {
                    if (ownModifier(key) != 0) {
                        modifierKey = key;
                    } else {
                        candidate = key;
                        candidateModifiers = event.modifiers() & MODIFIERS;
                    }
                }
            }
        }
        return true;
    }

    @Override
    public boolean keyReleased(Context context, KeyEvent event) {
        final int key = event.key();
        if (!listening) return false;
        if (key == candidate || (candidate == NONE && key == modifierKey)) {
            int chord = key == candidate ? candidateModifiers : event.modifiers() & MODIFIERS & ~ownModifier(key);
            InputConstants.Key input = InputConstants.Type.KEYBOARD.getOrCreate(key);
            if (!InputConstants.UNKNOWN.equals(input)) {
                finish(context, new Keybind(input, chord));
            } else {
                candidate = modifierKey = NONE;
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        // Wait for key-up to leave capture so the key's separate text event stays in capture.
        return listening;
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return listening;
    }

    @Override
    public void blur(Context context) {
        cancel(context);
    }

    @Override
    public void cancel(Context context) {
        listening = false;
        candidate = modifierKey = NONE;
    }

    private void finish(Context context, Keybind bind) {
        cancel(context);
        if (value.get().equals(bind) || !value.isValid(bind)) return;
        value.set(bind);
        context.commit();
    }

    private static int ownModifier(int key) {
        return switch (key) {
            case InputConstants.KEY_LCONTROL, InputConstants.KEY_RCONTROL -> MOD_CONTROL;
            case InputConstants.KEY_LALT, InputConstants.KEY_RALT -> MOD_ALT;
            case InputConstants.KEY_LSHIFT, InputConstants.KEY_RSHIFT -> MOD_SHIFT;
            case InputConstants.KEY_LGUI, InputConstants.KEY_RGUI -> MOD_SUPER;
            default -> 0;
        };
    }
}
