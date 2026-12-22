/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

abstract class SliderControl<T extends Number & Comparable<T>> extends SettingControl {
    private static final float TRACK_HEIGHT = 15;
    private static final float THUMB_WIDTH = 7;
    private static final float THUMB_HEIGHT = 9;
    private static final float VALUE_HEIGHT = 18;
    private static final float TRACK_INSET = THUMB_WIDTH / 2;
    private static final float TRACK_THICKNESS = 3;
    private static final float GAP = 2;
    private static final float CAPTION_PADDING = 8;
    private static final int THUMB = 0xffb6d2f3;
    private static final int THUMB_FOCUS_EDGE = 0xff102a40;
    private static final String SEPARATOR = "–";

    protected enum Endpoint { LOWER, UPPER }

    private final NumericScale<T> scale;
    private final ValueEditor lowerEditor;
    private final ValueEditor upperEditor;
    private final boolean wide;
    private float rowGap = GAP;
    private float valueHeight = VALUE_HEIGHT;
    private float trackHeight = TRACK_HEIGHT;
    private Endpoint focusedEndpoint = Endpoint.LOWER;
    private boolean valueFocused;
    private boolean dragging;
    private float dragStartX;
    private float lastDragX;
    private float dragOffset;
    private Endpoint dragEndpoint;

    protected SliderControl(Setting<?> setting, NumericScale<T> scale, boolean interval, boolean wide) {
        super(setting);
        this.scale = scale;
        lowerEditor = editorFor(Endpoint.LOWER);
        upperEditor = interval ? editorFor(Endpoint.UPPER) : null;
        this.wide = wide;
    }

    protected abstract T read(Endpoint endpoint);

    protected abstract void write(Endpoint endpoint, T value);

    protected final <V> void setValue(Setting<V> setting, V value) {
        if (dragging) {
            setting.preview(value);
        } else {
            setting.set(value);
        }
    }

    @Override
    public void sample(Context context) {
        rowGap = context.snap(GAP);
        valueHeight = context.snap(VALUE_HEIGHT);
        trackHeight = context.snap(TRACK_HEIGHT);
    }

    @Override
    public float height() {
        return rowGap + valueHeight + trackHeight;
    }

    @Override
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        EntryLayout layout = layoutEntries();
        float labelWidth = layout.lowerX() - x - 6;
        float baseline = editorY() + FontRenderer.baseline(TEXT_SIZE, FontRenderer.Weight.REGULAR, valueHeight);
        if (labelWidth > 0) {
            try (final GuiCanvas.Clip clip = paint.clip(x, editorY(), labelWidth, valueHeight)) {
                paint.text(setting().displayName(), x, baseline, TEXT_SIZE, FontRenderer.Weight.REGULAR, TEXT);
            }
        }
        boolean focused = context.focused(this);
        drawEditor(paint, lowerEditor, Endpoint.LOWER, layout.lowerX(), layout.lowerWidth(), focused, mouseX, mouseY);
        if (upperEditor != null) {
            drawEditor(paint, upperEditor, Endpoint.UPPER, layout.upperX(), layout.upperWidth(), focused, mouseX, mouseY);
            paint.text(SEPARATOR, layout.upperX() - layout.separatorWidth() - GAP,
                    baseline, TEXT_SIZE, FontRenderer.Weight.REGULAR, ACCENT);
        }

        boolean interval = upperEditor != null;
        float trackLeft = paint.snap(interval ? trackLeft() : x);
        float trackRight = paint.snap(interval ? trackLeft() + trackWidth() : x + width);
        float trackY = paint.snap(focusY() - TRACK_THICKNESS / 2);
        float thickness = Math.max(paint.pixel(), paint.snap(TRACK_THICKNESS));
        float lowerX = paint.snap(thumbX(Endpoint.LOWER));
        float upperX = interval ? paint.snap(thumbX(Endpoint.UPPER)) : lowerX;
        float start = interval ? lowerX : trackLeft;
        float end = interval ? upperX : paint.snap(x + width * scale.fraction(read(Endpoint.LOWER)));
        paint.rect(trackLeft, trackY, Math.max(0, trackRight - trackLeft), thickness, BORDER);
        paint.rect(start, trackY, Math.max(0, end - start), thickness, ACCENT);

        Endpoint trackFocus = focused && !valueFocused ? focusedEndpoint : null;
        if (upperEditor != null && trackFocus == Endpoint.LOWER) {
            drawThumb(paint, upperX, false);
            drawThumb(paint, lowerX, true);
        } else {
            drawThumb(paint, lowerX, trackFocus == Endpoint.LOWER);
            if (upperEditor != null) {
                drawThumb(paint, upperX, trackFocus == Endpoint.UPPER);
            }
        }
    }

    @Override
    public float focusY() {
        return trackTop() + trackHeight / 2;
    }

    @Override
    public void focusEntered(Context context, boolean backward) {
        focusedEndpoint = backward && upperEditor != null ? Endpoint.UPPER : Endpoint.LOWER;
        valueFocused = false;
    }

    @Override
    public boolean keepsFocusOnPress(float mouseX, float mouseY, int button) {
        layoutEntries();
        ValueEditor active = activeEditor();
        return active == null || active.contains(mouseX, mouseY);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (dragging) return true;
        layoutEntries();
        ValueEditor active = activeEditor();
        if (active != null && active.contains(mouseX, mouseY)) {
            return button == InputConstants.MOUSE_BUTTON_RIGHT
                    || active.mousePressed(context, this, mouseX, mouseY, button, modifiers);
        }
        Endpoint hit = valueEndpoint(mouseX, mouseY);
        boolean track = trackContains(mouseX, mouseY);
        if (button == InputConstants.MOUSE_BUTTON_RIGHT && contains(mouseX, mouseY)) {
            if (hit == null) {
                hit = track ? nearest(mouseX) : focusedEndpoint;
            }
            beginEditor(context, hit);
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (hit != null) {
            beginEditor(context, hit);
            return true;
        }
        if (!track) return false;
        if (active != null) {
            active.blur(context);
        }
        context.focus(this);
        context.capture(this);
        valueFocused = false;
        dragging = true;
        dragStartX = lastDragX = mouseX;
        dragOffset = 0;
        float lowerX = thumbX(Endpoint.LOWER);
        if (upperEditor == null || lowerX != thumbX(Endpoint.UPPER) || Math.abs(mouseX - lowerX) > TRACK_INSET) {
            dragEndpoint = focusedEndpoint = nearest(mouseX);
            float thumbOffset = thumbX(dragEndpoint) - mouseX;
            if (Math.abs(thumbOffset) <= TRACK_INSET) {
                dragOffset = thumbOffset;
            } else {
                updateDrag(mouseX);
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (!dragging) {
            ValueEditor active = activeEditor();
            return active != null && active.mouseDragged(mouseX);
        }
        updateDrag(mouseX);
        return true;
    }

    @Override
    public boolean mouseReleased(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (!dragging) {
            ValueEditor active = activeEditor();
            return active != null && active.mouseReleased(context, this, button);
        }
        if (mouseX != lastDragX) {
            updateDrag(mouseX);
        }
        final Endpoint endpoint = dragEndpoint;
        final T value = endpoint == null ? null : read(endpoint);
        endDrag(context);
        if (value != null && apply(endpoint, value)) {
            context.commit();
        }
        return true;
    }

    @Override
    public boolean keyPressed(Context context, int key, int modifiers, boolean repeat) {
        ValueEditor active = activeEditor();
        if (active != null && repeat && isEnter(key)) return true;
        if (active != null && active.keyPressed(context, this, key, modifiers, repeat, false)) return true;
        return handleKey(context, key, modifiers, repeat, active);
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        ValueEditor active = activeEditor();
        if (active != null && event.repeat() && isEnter(event.key())) return true;
        if (active != null && active.keyPressed(context, this, event, false)) return true;
        return handleKey(context, event.key(), event.modifiers(), event.repeat(), active);
    }

    private boolean handleKey(Context context, int key, int modifiers, boolean repeat, ValueEditor active) {
        if (key == InputConstants.KEY_TAB && upperEditor != null) {
            boolean backward = (modifiers & InputConstants.MOD_SHIFT) != 0;
            Endpoint next = backward ? Endpoint.LOWER : Endpoint.UPPER;
            if (next != focusedEndpoint) {
                if (active != null) {
                    active.blur(context);
                }
                focusedEndpoint = next;
                valueFocused = false;
                return true;
            }
        }
        if (active != null) return false;
        if (dragging && key == InputConstants.KEY_ESCAPE) {
            endDrag(context);
            return true;
        }
        if (dragging) return false;
        switch (key) {
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (!repeat) {
                    beginEditor(context, focusedEndpoint);
                }
                return true;
            }
            case InputConstants.KEY_LEFT, InputConstants.KEY_DOWN -> adjust(context, -1);
            case InputConstants.KEY_RIGHT, InputConstants.KEY_UP -> adjust(context, 1);
            default -> { return false; }
        }
        return true;
    }

    private static boolean isEnter(int key) {
        return key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        ValueEditor active = activeEditor();
        return active != null && active.charTyped(input);
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        ValueEditor active = activeEditor();
        return active != null && active.preedit(text, cursor, selectionLength);
    }

    @Override
    public ImeBounds imeBounds() {
        ValueEditor active = activeEditor();
        return active == null ? null : active.imeBounds();
    }

    @Override
    public void blur(Context context) {
        ValueEditor active = activeEditor();
        if (active != null) {
            active.blur(context);
        }
        endDrag(context);
    }

    @Override
    public void cancel(Context context) {
        lowerEditor.cancel();
        if (upperEditor != null) {
            upperEditor.cancel();
        }
        endDrag(context);
    }

    private void updateDrag(float mouseX) {
        if (dragEndpoint == null) {
            if (mouseX == dragStartX) return;
            dragEndpoint = focusedEndpoint = mouseX < dragStartX ? Endpoint.LOWER : Endpoint.UPPER;
            dragOffset = thumbX(dragEndpoint) - dragStartX;
        }
        lastDragX = mouseX;
        double fraction = (mouseX + dragOffset - trackLeft()) / trackWidth();
        apply(dragEndpoint, scale.atFraction(fraction));
    }

    private void endDrag(Context context) {
        if (!dragging) return;
        dragging = false;
        dragEndpoint = null;
        setting().clearPreview();
        context.releaseCapture(this);
    }

    private void adjust(Context context, int direction) {
        valueFocused = false;
        T value = scale.adjust(read(focusedEndpoint), direction);
        if (apply(focusedEndpoint, value)) {
            context.commit();
        }
    }

    private boolean apply(Endpoint endpoint, T value) {
        final T next = constrain(endpoint, value);
        if (next.equals(read(endpoint))) return false;
        try {
            write(endpoint, next);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private T constrain(Endpoint endpoint, T value) {
        if (upperEditor == null) return value;
        T other = read(endpoint == Endpoint.LOWER ? Endpoint.UPPER : Endpoint.LOWER);
        if (endpoint == Endpoint.LOWER && value.compareTo(other) > 0) return other;
        if (endpoint == Endpoint.UPPER && value.compareTo(other) < 0) return other;
        return value;
    }

    private ValueEditor editorFor(Endpoint endpoint) {
        return new ValueEditor(() -> scale.entryText(read(endpoint)), text -> write(endpoint, scale.parse(text)));
    }

    private ValueEditor activeEditor() {
        if (lowerEditor.editing()) return lowerEditor;
        if (upperEditor != null && upperEditor.editing()) return upperEditor;
        return null;
    }

    private void beginEditor(Context context, Endpoint endpoint) {
        ValueEditor active = activeEditor();
        if (active != null) {
            active.blur(context);
        }
        focusedEndpoint = endpoint;
        valueFocused = true;
        ValueEditor editor = endpoint == Endpoint.LOWER ? lowerEditor : upperEditor;
        editor.begin(context, this, true);
        layoutEntries();
    }

    private Endpoint valueEndpoint(float mouseX, float mouseY) {
        if (lowerEditor.contains(mouseX, mouseY)) return Endpoint.LOWER;
        if (upperEditor != null && upperEditor.contains(mouseX, mouseY)) return Endpoint.UPPER;
        return null;
    }

    private float editorY() {
        return y + rowGap;
    }

    private EntryLayout layoutEntries() {
        float editorY = editorY();
        float lowerWidth = entryWidth(lowerEditor, Endpoint.LOWER);
        float lowerX = x + width - lowerWidth;
        float upperWidth = 0;
        float upperX = x + width;
        float separatorWidth = 0;
        if (upperEditor != null) {
            separatorWidth = FontRenderer.width(SEPARATOR, TEXT_SIZE, FontRenderer.Weight.REGULAR);
            upperWidth = entryWidth(upperEditor, Endpoint.UPPER);
            upperX -= upperWidth;
            lowerX = upperX - lowerWidth - separatorWidth - 2 * GAP;
            upperEditor.layout(upperX, editorY, upperWidth, valueHeight, true);
        }
        lowerEditor.layout(lowerX, editorY, lowerWidth, valueHeight, true);
        return new EntryLayout(lowerX, lowerWidth, upperX, upperWidth, separatorWidth);
    }

    private float entryWidth(ValueEditor editor, Endpoint endpoint) {
        float caption = textWidth(scale.caption(read(endpoint))) + CAPTION_PADDING;
        if (wide) {
            float widest = Math.max(94, textWidth(Long.toString(Long.MIN_VALUE)) + CAPTION_PADDING);
            return Math.min(widest, editor.editing() ? Math.max(94, caption) : caption);
        }
        return editor.editing() ? 65 : Math.min(65, caption);
    }

    private void drawEditor(GuiCanvas paint, ValueEditor editor, Endpoint endpoint, float x, float width,
                            boolean focused, float mouseX, float mouseY) {
        boolean hovered = editor.contains(mouseX, mouseY);
        editor.draw(paint, x, editorY(), width, valueHeight,
                hovered || focused && valueFocused && focusedEndpoint == endpoint, false,
                editor.editing() ? null : fitCaption(scale.caption(read(endpoint)), width - CAPTION_PADDING), true);
    }

    private static String fitCaption(String caption, float width) {
        if (textWidth(caption) <= width) return caption;
        String ellipsis = "…";
        float limit = width - textWidth(ellipsis);
        for (int end = caption.length(); end > 0; end = caption.offsetByCodePoints(end, -1)) {
            String prefix = caption.substring(0, end);
            if (textWidth(prefix) <= limit) return prefix + ellipsis;
        }
        return ellipsis;
    }

    private static float textWidth(String text) {
        return FontRenderer.width(text, TEXT_SIZE, FontRenderer.Weight.REGULAR);
    }

    private float trackLeft() {
        return x + TRACK_INSET;
    }

    private float trackWidth() {
        return Math.max(1, width - THUMB_WIDTH);
    }

    private float trackTop() {
        return editorY() + valueHeight;
    }

    private boolean trackContains(float mouseX, float mouseY) {
        return hit(mouseX, mouseY, x, trackTop(), width, trackHeight);
    }

    private float thumbX(Endpoint endpoint) {
        return trackLeft() + trackWidth() * scale.fraction(read(endpoint));
    }

    private Endpoint nearest(float mouseX) {
        if (upperEditor == null) return Endpoint.LOWER;
        float lower = thumbX(Endpoint.LOWER);
        float upper = thumbX(Endpoint.UPPER);
        if (lower == upper && mouseX == lower) return focusedEndpoint;
        return mouseX <= (lower + upper) / 2 ? Endpoint.LOWER : Endpoint.UPPER;
    }

    private void drawThumb(GuiCanvas paint, float centerX, boolean focused) {
        float left = paint.snap(centerX - THUMB_WIDTH / 2);
        float top = paint.snap(focusY() - THUMB_HEIGHT / 2);
        float width = Math.max(paint.pixel(), paint.snap(THUMB_WIDTH));
        float height = Math.max(paint.pixel(), paint.snap(THUMB_HEIGHT));
        paint.rect(left, top, width, height, focused ? ACCENT : THUMB);
        if (focused) {
            paint.outline(left, top, width, height, 0, Math.max(paint.pixel(), paint.snap(LINE)), THUMB_FOCUS_EDGE);
        }
    }

    private record EntryLayout(float lowerX, float lowerWidth, float upperX, float upperWidth, float separatorWidth) {}
}
