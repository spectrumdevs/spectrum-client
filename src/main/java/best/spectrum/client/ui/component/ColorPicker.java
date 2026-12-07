/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.util.color.Rgba;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;

import java.util.EnumMap;

import static best.spectrum.client.util.animation.AnimationManager.Motion.REVEAL;
import static best.spectrum.client.util.render.font.FontRenderer.Weight.MEDIUM;
import static best.spectrum.client.util.render.font.FontRenderer.Weight.REGULAR;
import static com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_END;
import static com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_HOME;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER;
import static com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RETURN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_SPACE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
import static com.mojang.blaze3d.platform.InputConstants.KEY_UP;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

final class ColorPicker extends SettingControl {
    private static final float SURFACE_TOP = ROW_HEIGHT + 4;
    private static final float SURFACE_HEIGHT = 92;
    private static final float CHANNEL_TOP = SURFACE_TOP + SURFACE_HEIGHT + 5;
    private static final float CHANNEL_HEIGHT = 18;
    private static final float BODY_HEIGHT = CHANNEL_TOP + 4 * CHANNEL_HEIGHT - ROW_HEIGHT;
    private static final float HUE_WIDTH = 15;
    private static final float HEX_WIDTH = 69;
    private static final float BYTE_WIDTH = 28;
    private static final float GAP = 5;

    private static final int CHECKER_LIGHT = 0xffbbc9d3;
    private static final int CHECKER_DARK = 0xff778795;
    private static final int OPAQUE = 0xff000000;
    private static final int WHITE = 0xffffffff;
    private static final int HANDLE_FILL = 0xff203140;
    private static final int HANDLE_EDGE = 0xff102a40;
    private static final int CURSOR_EDGE = 0xff162334;
    private static final int PLANE_EDGE = 0x420a1828;
    private static final int HUE_EDITOR = 0xff19334a;
    private static final int REJECTED = 0xfff0adad;
    private static final int[] HUE_COLORS = {
            0xffff0000, 0xffffff00, 0xff00ff00, 0xff00ffff, 0xff0000ff, 0xffff00ff, 0xffff0000
    };

    private enum Part {
        DISCLOSURE, HEX, PLANE, HUE,
        RED(0), RED_VALUE(0), GREEN(1), GREEN_VALUE(1),
        BLUE(2), BLUE_VALUE(2), ALPHA(3), ALPHA_VALUE(3), DEGREES;

        final int channel;

        Part() {
            this(-1);
        }

        Part(int channel) {
            this.channel = channel;
        }

        boolean isEditor() {
            return this == HEX || this == DEGREES || channel >= 0 && VALUES[channel] == this;
        }
    }

    private static final Part[] TRACKS = {Part.RED, Part.GREEN, Part.BLUE, Part.ALPHA};
    private static final Part[] VALUES = {Part.RED_VALUE, Part.GREEN_VALUE, Part.BLUE_VALUE, Part.ALPHA_VALUE};
    private static final Part[] TAB_ORDER = {
            Part.DISCLOSURE, Part.HEX, Part.PLANE, Part.HUE, Part.RED, Part.RED_VALUE, Part.GREEN, Part.GREEN_VALUE,
            Part.BLUE, Part.BLUE_VALUE, Part.ALPHA, Part.ALPHA_VALUE
    };
    private static final String[] CHANNEL_LABELS = {"R", "G", "B", "A"};

    private final ColorSetting color;
    private final EnumMap<Part, ValueEditor> editors = new EnumMap<>(Part.class);
    private ColorPickerValue committed;
    private ColorPickerValue preview;
    private Part focusedPart = Part.DISCLOSURE;
    private Part editing;
    private Part dragging;
    private boolean expanded;
    private float reveal;

    ColorPicker(ColorSetting color, boolean expanded) {
        super(color);
        this.color = color;
        this.expanded = expanded;
        reveal = expanded ? 1 : 0;
        committed = ColorPickerValue.from(color.get());
        for (Part part : Part.values()) {
            if (part.isEditor()) {
                editors.put(part, new ValueEditor(() -> caption(part, committed), text -> applyDraft(part, text),
                        text -> previewDraft(part, text), color::get));
            }
        }
    }

    @Override
    public boolean expanded() {
        return expanded;
    }

    @Override
    public float height() {
        return ROW_HEIGHT + BODY_HEIGHT * reveal;
    }

    @Override
    public void sample(Context context) {
        syncColor();
        reveal = context.animations().animate(this, expanded, REVEAL, reveal);
    }

    @Override
    @SuppressWarnings("try")
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        if (mouseX < 0 || mouseY < 0) {
            mouseX = Float.NaN;
            mouseY = Float.NaN;
        }
        ColorPickerValue shown = shown();
        boolean focused = context.focused(this);
        drawDisclosure(paint, shown.rgba(), focused && focusedPart == Part.DISCLOSURE, mouseX, mouseY);
        if (expanded) {
            drawEditor(paint, Part.HEX, shown, mouseX, mouseY, true);
        }
        if (reveal <= 0) return;

        try (final GuiCanvas.Clip clip = paint.clip(x, y + ROW_HEIGHT, width, height() - ROW_HEIGHT)) {
            drawPlane(paint, shown, focused && focusedPart == Part.PLANE);
            drawHue(paint, shown, focused && focusedPart == Part.HUE);
            for (int channel = 0; channel < TRACKS.length; channel++) {
                drawChannel(paint, shown.rgba(), channel, focused && focusedPart == TRACKS[channel]);
                drawEditor(paint, VALUES[channel], shown, mouseX, mouseY, false);
            }
            if (editing == Part.DEGREES) {
                drawDegrees(paint, shown, mouseX, mouseY);
            }
        }
    }

    private void drawDisclosure(GuiCanvas paint, Rgba color, boolean focused, float mouseX, float mouseY) {
        Bounds header = bounds(Part.DISCLOSURE);
        Bounds swatch = new Bounds(header.right() - CONTROL_HEIGHT, y + (ROW_HEIGHT - 14) / 2, CONTROL_HEIGHT, 14)
                .snapped(paint);
        boolean highlight = focused || header.hit(mouseX, mouseY);
        float frame = Math.max(paint.pixel(), paint.snap(LINE));
        checkerboard(paint, swatch);
        paint.rect(swatch.x, swatch.y, swatch.width, swatch.height, color.argb());
        paint.outline(swatch.x, swatch.y, swatch.width, swatch.height, 0, frame, highlight ? FOCUS : BORDER);

        String label = setting().displayName();
        float labelWidth = Math.min(FontRenderer.width(label, TEXT_SIZE, REGULAR), swatch.x - x - 13);
        drawLabel(paint, label, labelWidth + 0.5f);
        float centerX = x + labelWidth + 7;
        float centerY = y + ROW_HEIGHT / 2;
        double angle = reveal * Math.PI / 2;
        float axisX = (float) Math.cos(angle);
        float axisY = (float) Math.sin(angle);
        float tipX = centerX + 2 * axisX;
        float tipY = centerY + 2 * axisY;
        paint.line(centerX - axisX + 2.5f * axisY, centerY - axisY - 2.5f * axisX, tipX, tipY, frame, ACCENT);
        paint.line(tipX, tipY, centerX - axisX - 2.5f * axisY, centerY - axisY + 2.5f * axisX, frame, ACCENT);
    }

    private void drawPlane(GuiCanvas paint, ColorPickerValue shown, boolean focused) {
        Bounds plane = bounds(Part.PLANE).snapped(paint);
        int hue = ColorPickerValue.rgb(shown.hue(), 1, 1, 255).argb();
        horizontalGradient(paint, plane, WHITE, hue);
        paint.gradient(plane.x, plane.y, plane.width, plane.height, 0, OPAQUE);
        float pixel = paint.pixel();
        paint.outline(plane.x, plane.y, plane.width, plane.height, 0, pixel, focused ? FOCUS : PLANE_EDGE);
        float cursorX = plane.x + (float) Math.clamp(shown.saturation() * plane.width, 5, plane.width - 5);
        float cursorY = plane.y + (float) Math.clamp((1 - shown.brightness()) * plane.height, 5, plane.height - 5);
        Bounds cursor = new Bounds(cursorX - 4.5f, cursorY - 4.5f, 9, 9).snapped(paint);
        paint.outline(cursor.x, cursor.y, cursor.width, cursor.height, 0, pixel, CURSOR_EDGE);
        paint.outline(cursor.x + pixel, cursor.y + pixel, cursor.width - 2 * pixel, cursor.height - 2 * pixel,
                0, pixel, WHITE);
    }

    private void drawHue(GuiCanvas paint, ColorPickerValue shown, boolean focused) {
        Bounds hue = bounds(Part.HUE).snapped(paint);
        int stops = HUE_COLORS.length - 1;
        for (int i = 0; i < stops; i++) {
            float top = hue.y + hue.height * i / stops;
            float bottom = hue.y + hue.height * (i + 1) / stops;
            paint.gradient(hue.x, top, hue.width, bottom - top, HUE_COLORS[i], HUE_COLORS[i + 1]);
        }
        float thumbY = hue.y + (float) (shown.hue() / 360) * (hue.height - 4);
        drawHandle(paint, new Bounds(hue.x, thumbY, hue.width, 4), focused);
        float pulse = editors.get(Part.DEGREES).rejectionPulse();
        if (pulse > 0) {
            paint.outline(hue.x, hue.y, hue.width, hue.height, 0, paint.pixel(),
                    Math.round(pulse * 255) << 24 | REJECTED & 0x00ffffff);
        }
    }

    private void drawDegrees(GuiCanvas paint, ColorPickerValue shown, float mouseX, float mouseY) {
        Bounds field = bounds(Part.DEGREES);
        Bounds popup = degreesPopup().snapped(paint);
        paint.rect(popup.x, popup.y, popup.width, popup.height, HUE_EDITOR);
        paint.outline(popup.x, popup.y, popup.width, popup.height, 0, paint.pixel(), BORDER);
        float baseline = field.y + field.height / 2 + 3.5f;
        paint.text("Hue", popup.x + 4, baseline, TEXT_SIZE, REGULAR, TEXT);
        paint.text("°", field.right() + 2, baseline, TEXT_SIZE, REGULAR, TEXT);
        drawEditor(paint, Part.DEGREES, shown, mouseX, mouseY, false);
    }

    private void drawChannel(GuiCanvas paint, Rgba rgba, int channel, boolean focused) {
        Bounds row = bounds(TRACKS[channel]);
        Bounds ramp = new Bounds(row.x, row.y + (row.height - 7) / 2, row.width, 7).snapped(paint);
        if (channel == 3) {
            checkerboard(paint, ramp);
        }
        int low = replaceChannel(rgba, channel, 0).argb();
        int high = replaceChannel(rgba, channel, 255).argb();
        if (channel != 3) {
            low |= OPAQUE;
            high |= OPAQUE;
        }
        horizontalGradient(paint, ramp, low, high);
        float thumbX = ramp.x + channelValue(rgba, channel) * (ramp.width - 5) / 255;
        drawHandle(paint, new Bounds(thumbX, row.y + (row.height - 11) / 2, 5, 11), focused);
        paint.text(CHANNEL_LABELS[channel], x, row.y + row.height / 2 + 3.5f, TEXT_SIZE, MEDIUM, MUTED);
    }

    private void drawEditor(GuiCanvas paint, Part part, ColorPickerValue shown,
                            float mouseX, float mouseY, boolean framed) {
        Bounds field = bounds(part).snapped(paint);
        editors.get(part).draw(paint, field.x, field.y, field.width, field.height, field.hit(mouseX, mouseY),
                framed, caption(part, shown), true);
    }

    private static void drawHandle(GuiCanvas paint, Bounds bounds, boolean focused) {
        Bounds handle = bounds.snapped(paint);
        paint.rect(handle.x, handle.y, handle.width, handle.height, focused ? FOCUS : HANDLE_FILL);
        paint.outline(handle.x, handle.y, handle.width, handle.height, 0, paint.pixel(), focused ? HANDLE_EDGE : WHITE);
    }

    private static void horizontalGradient(GuiCanvas paint, Bounds bounds, int left, int right) {
        paint.gradient(bounds.x, bounds.y, bounds.width, bounds.height, left, left, right, right);
    }

    private static void checkerboard(GuiCanvas paint, Bounds bounds) {
        int cell = 4;
        paint.rect(bounds.x, bounds.y, bounds.width, bounds.height, CHECKER_DARK);
        for (int row = 0; row * cell < bounds.height; row++) {
            float top = paint.snap(bounds.y + row * cell);
            float bottom = Math.min(bounds.bottom(), paint.snap(bounds.y + (row + 1) * cell));
            for (int column = row % 2; column * cell < bounds.width; column += 2) {
                float left = paint.snap(bounds.x + column * cell);
                float right = Math.min(bounds.right(), paint.snap(bounds.x + (column + 1) * cell));
                paint.rect(left, top, right - left, bottom - top, CHECKER_LIGHT);
            }
        }
    }

    @Override
    public void focusEntered(Context context, boolean backward) {
        focusPart(context, backward && expanded ? Part.ALPHA_VALUE : Part.DISCLOSURE);
    }

    @Override
    public float focusY() {
        Bounds focused = bounds(focusedPart);
        return focused.y + focused.height / 2;
    }

    @Override
    public boolean keepsFocusOnPress(float mouseX, float mouseY, int button) {
        return dragging != null || editing != null
                && (editing == Part.DEGREES ? degreesPopup() : bounds(editing)).hit(mouseX, mouseY);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (dragging != null) return true;
        if (button != MOUSE_BUTTON_LEFT && button != MOUSE_BUTTON_RIGHT) return false;
        syncColor();
        Part part = partAt(mouseX, mouseY, button == MOUSE_BUTTON_RIGHT);
        if (part == null) return false;

        if (button == MOUSE_BUTTON_RIGHT) {
            Part precise = part == Part.HUE ? Part.DEGREES : part.channel >= 0 ? VALUES[part.channel] : part;
            if (!precise.isEditor()) return false;
            if (editing != precise) {
                beginDraft(context, precise, true);
            }
            return true;
        }
        if (part.isEditor()) {
            if (part == Part.DEGREES && !bounds(part).hit(mouseX, mouseY)) return true;
            if (editing != part) {
                beginDraft(context, part, false);
            }
            layoutEditor(part);
            return editors.get(part).mousePressed(context, this, mouseX, mouseY, button, modifiers);
        }

        finishDraft(context);
        context.focus(this);
        focusedPart = part;
        if (part == Part.DISCLOSURE) {
            expanded = !expanded;
        } else {
            dragging = part;
            preview = committed;
            context.capture(this);
            pick(mouseX, mouseY);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (dragging != null) {
            if (button == MOUSE_BUTTON_LEFT) {
                pick(mouseX, mouseY);
            }
            return true;
        }
        if (editing == null || button != MOUSE_BUTTON_LEFT) return false;
        layoutEditor(editing);
        return editors.get(editing).mouseDragged(mouseX);
    }

    @Override
    public boolean mouseReleased(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (dragging != null && button == MOUSE_BUTTON_LEFT) {
            pick(mouseX, mouseY);
            ColorPickerValue next = preview;
            stopDrag(context);
            if (setCommitted(next)) {
                context.commit();
            }
            return true;
        }
        return editing != null && editors.get(editing).mouseReleased(context, this, button);
    }

    @Override
    public boolean keyPressed(Context context, int key, int modifiers, boolean repeat) {
        if (dragging != null) {
            if (key == KEY_ESCAPE) {
                stopDrag(context);
            }
            return true;
        }
        if (key == KEY_TAB) return tab(context, (modifiers & MOD_SHIFT) != 0);
        if (editing != null) {
            ValueEditor editor = editors.get(editing);
            boolean handled = editor.keyPressed(context, this, key, modifiers, repeat, false);
            if (!editor.editing()) {
                focusedPart = switch (editing) {
                    case HEX -> Part.DISCLOSURE;
                    case DEGREES -> Part.HUE;
                    default -> TRACKS[editing.channel];
                };
                clearDraft();
            }
            return handled;
        }

        syncColor();
        boolean activate = key == KEY_RETURN || key == KEY_NUMPADENTER || key == KEY_SPACE;
        if (focusedPart == Part.DISCLOSURE) {
            if (!activate && key != KEY_LEFT && key != KEY_RIGHT) return false;
            if (!repeat) {
                expanded = activate ? !expanded : key == KEY_RIGHT;
            }
            return true;
        }
        if (!expanded) return false;
        if (activate && focusedPart != Part.PLANE) {
            if (!repeat) {
                Part editor = focusedPart == Part.HUE ? Part.DEGREES : VALUES[focusedPart.channel];
                beginDraft(context, editor, true);
            }
            return true;
        }

        ColorPickerValue next = focusedPart == Part.PLANE ? adjustPlane(key, modifiers) : adjustSlider(key);
        if (next == null) return false;
        if (color.isValid(next.rgba()) && setCommitted(next)) {
            context.commit();
        }
        return true;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        return editing != null && editors.get(editing).charTyped(input);
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return editing != null && editors.get(editing).preedit(text, cursor, selectionLength);
    }

    @Override
    public ImeBounds imeBounds() {
        if (editing == null) return null;
        layoutEditor(editing);
        return editors.get(editing).imeBounds();
    }

    @Override
    public void blur(Context context) {
        finishDraft(context);
        stopDrag(context);
        focusedPart = Part.DISCLOSURE;
    }

    @Override
    public void cancel(Context context) {
        if (editing != null) {
            ValueEditor editor = editors.get(editing);
            editor.mouseReleased(context, this, MOUSE_BUTTON_LEFT);
            editor.cancel();
        }
        clearDraft();
        stopDrag(context);
        focusedPart = Part.DISCLOSURE;
    }

    private boolean tab(Context context, boolean backward) {
        Part origin = focusedPart == Part.DEGREES ? Part.HUE : focusedPart;
        finishDraft(context);
        if (!expanded) return false;
        for (int i = 0; i < TAB_ORDER.length; i++) {
            if (TAB_ORDER[i] != origin) continue;
            int next = i + (backward ? -1 : 1);
            if (next < 0 || next >= TAB_ORDER.length) return false;
            focusPart(context, TAB_ORDER[next]);
            return true;
        }
        return false;
    }

    private void focusPart(Context context, Part part) {
        focusedPart = part;
        if (part.isEditor()) {
            beginDraft(context, part, true);
        }
    }

    private void beginDraft(Context context, Part part, boolean selectAll) {
        finishDraft(context);
        syncColor();
        editing = part;
        focusedPart = part;
        preview = committed;
        layoutEditor(part);
        editors.get(part).begin(context, this, selectAll);
    }

    private void finishDraft(Context context) {
        if (editing == null) return;
        editors.get(editing).blur(context);
        clearDraft();
    }

    private void clearDraft() {
        editing = null;
        preview = null;
    }

    private void layoutEditor(Part part) {
        Bounds field = bounds(part);
        editors.get(part).layout(field.x, field.y, field.width, field.height, true);
    }

    private void previewDraft(Part part, String text) {
        // Wait for six hex digits before previewing so shorthand does not flash while typing.
        if (part == Part.HEX && ColorPickerValue.hexDigits(text).length() < 6) return;
        try {
            ColorPickerValue next = parseDraft(part, text);
            if (color.isValid(next.rgba())) {
                preview = next;
            }
        } catch (IllegalArgumentException ignored) {
            // Keep the last valid preview while the draft is incomplete.
        }
    }

    private void applyDraft(Part part, String text) {
        setCommitted(parseDraft(part, text));
    }

    private ColorPickerValue parseDraft(Part part, String text) {
        ColorPickerValue base = shown();
        return switch (part) {
            case HEX -> base.withRgba(ColorPickerValue.parseHex(text, committed.rgba().alpha()));
            case DEGREES -> base.withHue(ColorPickerValue.parseWholeNumber(text, 360));
            default -> base.withRgba(replaceChannel(base.rgba(), part.channel, ColorPickerValue.parseWholeNumber(text, 255)));
        };
    }

    private void pick(float mouseX, float mouseY) {
        Bounds area = bounds(dragging);
        ColorPickerValue base = shown();
        ColorPickerValue next = switch (dragging) {
            case PLANE -> base.withSurface(fraction(mouseX, area.x, area.width),
                    1 - fraction(mouseY, area.y, area.height));
            case HUE -> base.withHue(Math.round(360 * fraction(mouseY, area.y + 2, area.height - 4)));
            default -> base.withRgba(replaceChannel(base.rgba(), dragging.channel,
                    (int) Math.round(255 * fraction(mouseX, area.x + 2.5f, area.width - 5))));
        };
        if (color.isValid(next.rgba())) {
            preview = next;
        }
    }

    private void stopDrag(Context context) {
        if (dragging == null) return;
        dragging = null;
        preview = null;
        context.releaseCapture(this);
    }

    private static double fraction(float position, float start, float length) {
        return Math.clamp((position - start) / Math.max(length, 1), 0, 1);
    }

    private ColorPickerValue adjustPlane(int key, int modifiers) {
        double step = (modifiers & MOD_SHIFT) != 0 ? 0.1 : 0.01;
        double saturation = committed.saturation();
        double brightness = committed.brightness();
        switch (key) {
            case KEY_LEFT -> saturation -= step;
            case KEY_RIGHT -> saturation += step;
            case KEY_UP -> brightness += step;
            case KEY_DOWN -> brightness -= step;
            case KEY_HOME -> saturation = 0;
            case KEY_END -> saturation = 1;
            default -> { return null; }
        }
        return committed.withSurface(Math.clamp(saturation, 0, 1), Math.clamp(brightness, 0, 1));
    }

    private ColorPickerValue adjustSlider(int key) {
        boolean hue = focusedPart == Part.HUE;
        int max = hue ? 360 : 255;
        int value = hue ? (int) Math.round(committed.hue()) : channelValue(committed.rgba(), focusedPart.channel);
        switch (key) {
            case KEY_LEFT -> value--;
            case KEY_RIGHT -> value++;
            case KEY_UP -> value += hue ? -1 : 1;
            case KEY_DOWN -> value += hue ? 1 : -1;
            case KEY_PAGEUP -> value += hue ? -10 : 10;
            case KEY_PAGEDOWN -> value += hue ? 10 : -10;
            case KEY_HOME -> value = 0;
            case KEY_END -> value = max;
            default -> { return null; }
        }
        value = Math.clamp(value, 0, max);
        return hue ? committed.withHue(value) : committed.withRgba(replaceChannel(committed.rgba(), focusedPart.channel, value));
    }

    private void syncColor() {
        if (editing == null && dragging == null && !committed.rgba().equals(color.get())) {
            committed = committed.withRgba(color.get());
        }
    }

    private boolean setCommitted(ColorPickerValue next) {
        boolean changed = !color.get().equals(next.rgba());
        if (changed) {
            color.set(next.rgba());
        }
        committed = next;
        return changed;
    }

    private ColorPickerValue shown() {
        return preview == null ? committed : preview;
    }

    private Part partAt(float mouseX, float mouseY, boolean wholeChannel) {
        if (bounds(Part.DISCLOSURE).hit(mouseX, mouseY)) return Part.DISCLOSURE;
        if (!expanded || mouseY >= y + height()) return null;
        if (editing == Part.DEGREES && degreesPopup().hit(mouseX, mouseY)) return Part.DEGREES;
        for (int i = 1; i < 4; i++) {
            Part part = TAB_ORDER[i];
            if (bounds(part).hit(mouseX, mouseY)) return part;
        }
        for (int channel = 0; channel < TRACKS.length; channel++) {
            Part value = VALUES[channel];
            if (bounds(value).hit(mouseX, mouseY)) return value;
            Bounds track = bounds(TRACKS[channel]);
            if (track.hit(mouseX, mouseY) || wholeChannel && hit(mouseX, mouseY, x, track.y, width, track.height)) {
                return TRACKS[channel];
            }
        }
        return null;
    }

    private Bounds degreesPopup() {
        Bounds field = bounds(Part.DEGREES);
        return new Bounds(field.x - 25, field.y - 2, field.width + 38, field.height + 4);
    }

    private Bounds bounds(Part part) {
        float surfaceY = y + SURFACE_TOP;
        float hueX = x + width - 1 - HUE_WIDTH;
        return switch (part) {
            case DISCLOSURE -> new Bounds(x, y, width - (expanded ? HEX_WIDTH + GAP : 0), ROW_HEIGHT);
            case HEX -> new Bounds(x + width - HEX_WIDTH, y + (ROW_HEIGHT - CONTROL_HEIGHT) / 2,
                    HEX_WIDTH, CONTROL_HEIGHT);
            case PLANE -> new Bounds(x + 1, surfaceY, hueX - GAP - x - 1, SURFACE_HEIGHT);
            case HUE -> new Bounds(hueX, surfaceY, HUE_WIDTH, SURFACE_HEIGHT);
            case DEGREES -> new Bounds(hueX - BYTE_WIDTH - 20, surfaceY + 4, BYTE_WIDTH, 16);
            default -> {
                float channelY = y + CHANNEL_TOP + part.channel * CHANNEL_HEIGHT;
                if (part.isEditor()) {
                    yield new Bounds(x + width - BYTE_WIDTH, channelY, BYTE_WIDTH, CHANNEL_HEIGHT);
                }
                yield new Bounds(x + 12, channelY, width - 12 - GAP - BYTE_WIDTH, CHANNEL_HEIGHT);
            }
        };
    }

    private static String caption(Part part, ColorPickerValue value) {
        return switch (part) {
            case HEX -> value.rgba().toHex();
            case DEGREES -> Long.toString(Math.round(value.hue()));
            default -> Integer.toString(channelValue(value.rgba(), part.channel));
        };
    }

    private static int channelValue(Rgba rgba, int channel) {
        return switch (channel) {
            case 0 -> rgba.red();
            case 1 -> rgba.green();
            case 2 -> rgba.blue();
            case 3 -> rgba.alpha();
            default -> throw new IllegalArgumentException("Invalid RGBA channel: " + channel);
        };
    }

    private static Rgba replaceChannel(Rgba rgba, int channel, int value) {
        return switch (channel) {
            case 0 -> new Rgba(value, rgba.green(), rgba.blue(), rgba.alpha());
            case 1 -> new Rgba(rgba.red(), value, rgba.blue(), rgba.alpha());
            case 2 -> new Rgba(rgba.red(), rgba.green(), value, rgba.alpha());
            case 3 -> new Rgba(rgba.red(), rgba.green(), rgba.blue(), value);
            default -> throw new IllegalArgumentException("Invalid RGBA channel: " + channel);
        };
    }

    private record Bounds(float x, float y, float width, float height) {
        float right() {
            return x + width;
        }

        float bottom() {
            return y + height;
        }

        boolean hit(float mouseX, float mouseY) {
            return SettingControl.hit(mouseX, mouseY, x, y, width, height);
        }

        Bounds snapped(GuiCanvas paint) {
            float left = paint.snap(x);
            float top = paint.snap(y);
            return new Bounds(left, top, paint.snap(right()) - left, paint.snap(bottom()) - top);
        }
    }
}
