/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.util.render.GuiCanvas;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class ValueEditor {
    private static final float PADDING = 4;
    private static final int ERROR = 0xfff0adad;
    private static final long ERROR_PULSE_NANOS = 300_000_000;

    private final Supplier<String> current;
    private final Consumer<String> apply;
    private final Consumer<String> preview;
    private final Supplier<?> commitSnapshot;
    private final TextBuffer buffer = new TextBuffer();
    private final TextBuffer idle = new TextBuffer();
    private SettingControl dragOwner;
    private String original;
    private boolean invalid;
    private long rejectedAt;
    private boolean rightAligned;
    private float x;
    private float y;
    private float width;
    private float height;

    public ValueEditor(Supplier<String> current, Consumer<String> apply) {
        this(current, apply, draft -> {});
    }

    public ValueEditor(Supplier<String> current, Consumer<String> apply, Consumer<String> preview) {
        this(current, apply, preview, current);
    }

    public ValueEditor(Supplier<String> current, Consumer<String> apply, Consumer<String> preview,
                       Supplier<?> commitSnapshot) {
        this.current = current;
        this.apply = apply;
        this.preview = preview;
        this.commitSnapshot = commitSnapshot;
    }

    public boolean editing() {
        return original != null;
    }

    public void begin(SettingControl.Context context, SettingControl owner, boolean selectAll) {
        context.focus(owner);
        if (editing()) return;
        original = current.get();
        buffer.set(original);
        if (selectAll) {
            buffer.selectAll();
        }
        invalid = false;
        rejectedAt = 0;
    }

    public void layout(float x, float y, float width, float height) {
        layout(x, y, width, height, rightAligned);
    }

    public void layout(float x, float y, float width, float height, boolean rightAligned) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.rightAligned = rightAligned;
        buffer.position(x + PADDING, y, width - 2 * PADDING, height, SettingControl.TEXT_SIZE, rightAligned);
    }

    public boolean contains(float mouseX, float mouseY) {
        return SettingControl.hit(mouseX, mouseY, x, y, width, height);
    }

    public boolean mousePressed(SettingControl.Context context, SettingControl owner, float mouseX, float mouseY,
                                int button, int modifiers) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !contains(mouseX, mouseY)) return false;
        begin(context, owner, false);
        buffer.placeCaret(mouseX, (modifiers & InputConstants.MOD_SHIFT) != 0);
        dragOwner = owner;
        context.capture(owner);
        return true;
    }

    public boolean mouseDragged(float mouseX) {
        if (dragOwner == null || !editing()) return false;
        buffer.placeCaret(mouseX, true);
        return true;
    }

    public boolean mouseReleased(SettingControl.Context context, SettingControl owner, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || dragOwner != owner) return false;
        releaseDrag(context);
        return true;
    }

    public boolean keyPressed(SettingControl.Context context, SettingControl owner, int key, int modifiers,
                              boolean repeat) {
        return keyPressed(context, owner, key, modifiers, repeat, true);
    }

    public boolean keyPressed(SettingControl.Context context, SettingControl owner, int key, int modifiers,
                              boolean repeat, boolean clearFocus) {
        if (!editing()) return false;
        if (handleEditCommand(context, owner, key, clearFocus)) return true;
        if (key == InputConstants.KEY_TAB) return false;
        String oldDraft = buffer.value();
        buffer.keyPressed(context, key, modifiers);
        changed(oldDraft);
        return true;
    }

    public boolean keyPressed(SettingControl.Context context, SettingControl owner, KeyEvent event,
                              boolean clearFocus) {
        if (!editing()) return false;
        if (handleEditCommand(context, owner, event.key(), clearFocus)) return true;
        if (event.key() == InputConstants.KEY_TAB) return false;
        String oldDraft = buffer.value();
        buffer.keyPressed(context, event);
        changed(oldDraft);
        return true;
    }

    private boolean handleEditCommand(SettingControl.Context context, SettingControl owner, int key,
                                      boolean clearFocus) {
        if (key == InputConstants.KEY_ESCAPE) {
            releaseDrag(context);
            cancel();
            if (clearFocus) {
                context.clearFocus(owner);
            }
            return true;
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (!buffer.composing() && apply(context)) {
                releaseDrag(context);
                cancel();
                if (clearFocus) {
                    context.clearFocus(owner);
                }
            }
            return true;
        }
        return false;
    }

    public boolean charTyped(String input) {
        if (!editing()) return false;
        String oldDraft = buffer.value();
        buffer.charTyped(input);
        changed(oldDraft);
        return true;
    }

    private void changed(String oldDraft) {
        if (oldDraft.equals(buffer.value())) return;
        invalid = false;
        preview.accept(buffer.value());
    }

    public boolean preedit(String text, int cursor, int selectionLength) {
        return editing() && buffer.preedit(text, cursor, selectionLength);
    }

    public SettingControl.ImeBounds imeBounds() {
        return editing() ? buffer.imeBounds() : null;
    }

    public void blur(SettingControl.Context context) {
        releaseDrag(context);
        if (!editing()) return;
        boolean accepted = apply(context);
        cancel();
        if (!accepted) {
            rejectedAt = System.nanoTime();
        }
    }

    public void cancel() {
        dragOwner = null;
        original = null;
        invalid = false;
        rejectedAt = 0;
        buffer.clearPreedit();
    }

    private boolean apply(SettingControl.Context context) {
        String draft = buffer.value();
        if (original.equals(draft)) return true;
        Object before = commitSnapshot.get();
        try {
            apply.accept(draft);
        } catch (IllegalArgumentException rejected) {
            invalid = true;
            return false;
        }
        if (!Objects.equals(before, commitSnapshot.get())) {
            context.commit();
        }
        return true;
    }

    private void releaseDrag(SettingControl.Context context) {
        if (dragOwner == null) return;
        SettingControl owner = dragOwner;
        dragOwner = null;
        context.releaseCapture(owner);
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height, boolean hovered) {
        draw(paint, x, y, width, height, hovered, true);
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height,
                     boolean hovered, boolean framed) {
        draw(paint, x, y, width, height, hovered, framed, null);
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height,
                     boolean hovered, boolean framed, String caption) {
        draw(paint, x, y, width, height, hovered, framed, caption, false);
    }

    public void draw(GuiCanvas paint, float x, float y, float width, float height,
                     boolean hovered, boolean framed, String caption, boolean rightAligned) {
        float right = paint.snap(x + width);
        float bottom = paint.snap(y + height);
        x = paint.snap(x);
        y = paint.snap(y);
        width = right - x;
        height = bottom - y;
        layout(x, y, width, height, rightAligned);
        boolean editing = editing();
        float pulse = rejectionPulse();
        if (framed || hovered || editing || pulse > 0) {
            int border = editing || hovered ? SettingControl.FOCUS : SettingControl.BORDER;
            int feedback = SettingControl.mix(border, ERROR, invalid ? 1 : pulse);
            paint.rect(x, y, width, height, SettingControl.CONTROL);
            paint.outline(x, y, width, height, 0, Math.max(paint.pixel(), paint.snap(SettingControl.LINE)), feedback);
        }
        if (editing) {
            buffer.draw(paint, x + PADDING, y, width - 2 * PADDING, height,
                    SettingControl.TEXT, true, SettingControl.TEXT_SIZE, rightAligned);
        } else {
            String text = caption == null ? current.get() : caption;
            if (!text.equals(idle.value())) {
                idle.set(text);
            }
            int ink = framed ? SettingControl.TEXT : SettingControl.mix(SettingControl.ACCENT, ERROR, pulse);
            idle.draw(paint, x + PADDING, y, width - 2 * PADDING, height,
                    ink, false, SettingControl.TEXT_SIZE, rightAligned);
        }
    }

    public float rejectionPulse() {
        return rejectedAt == 0 ? 0
                : Math.max(0, 1 - (System.nanoTime() - rejectedAt) / (float) ERROR_PULSE_NANOS);
    }
}
