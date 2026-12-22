/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.KeybindSetting;
import best.spectrum.client.module.setting.NumberSetting;
import best.spectrum.client.module.setting.RangeSetting;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.module.setting.RegistrySetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.TextSetting;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.Mth;

public abstract class SettingControl {
    protected static final int TEXT = 0xfff9fcff;
    protected static final int ACCENT = 0xffc6e7ff;
    protected static final int BORDER = 0xff6083a2;
    protected static final int FOCUS = 0xff96c6e8;
    protected static final int MUTED = 0xffe0effc;
    protected static final int CONTROL = 0xa3102740;
    protected static final float LINE = 1;
    protected static final float ROW_HEIGHT = 23;
    protected static final float CONTROL_HEIGHT = 19;
    protected static final float TEXT_SIZE = 11;

    private final Setting<?> setting;
    private final Object visibilityChannel = new Object();
    private float visibility = 1;
    protected float x;
    protected float y;
    protected float width;

    protected SettingControl(Setting<?> setting) {
        this.setting = setting;
    }

    public static SettingControl create(Setting<?> setting) {
        return create(setting, ClickGuiState.ChoiceList.DEFAULT, false);
    }

    public static SettingControl create(Setting<?> setting, ClickGuiState.ChoiceList choiceList, boolean expanded) {
        return switch (setting) {
            case BooleanSetting value -> new Checkbox(value);
            case TextSetting value when value.hasChoices() -> Dropdown.create(value, choiceList, expanded);
            case TextSetting value -> new TextField(value);
            case KeybindSetting value -> new KeybindControl(value);
            case NumberSetting<?> value -> new Slider<>(value);
            case RangeSetting value -> new RangeSlider(value);
            case ColorSetting value -> new ColorPicker(value, expanded);
            case EnumSetting<?> value -> Dropdown.create(value, choiceList, expanded);
            case EnumMultiSelectSetting<?> value -> Dropdown.create(value, choiceList, expanded);
            case RegistrySetting<?> value -> Dropdown.create(value, choiceList, expanded);
            case RegistryMultiSelectSetting<?> value -> Dropdown.create(value, choiceList, expanded);
        };
    }

    public final Setting<?> setting() {
        return setting;
    }

    public final boolean isVisible() {
        return setting == null || setting.isVisible();
    }

    public final void sampleVisibility(Context context, boolean visible) {
        visibility = context.animations().animate(visibilityChannel, visible, Motion.REVEAL);
    }

    public final float visibility() {
        return visibility;
    }

    public final void layout(float x, float y, float width) {
        this.x = x;
        this.y = y;
        this.width = width;
    }

    public void sample(Context context) {}

    public float height() {
        return ROW_HEIGHT;
    }

    public boolean contains(float mouseX, float mouseY) {
        return hit(mouseX, mouseY, x, y, width, height());
    }

    public abstract void draw(GuiCanvas paint, Context context, float mouseX, float mouseY);

    public boolean focusable() {
        return true;
    }

    public float focusY() {
        return y + ROW_HEIGHT / 2;
    }

    public void focusEntered(Context context, boolean backward) {}

    public boolean keepsFocusOnPress(float mouseX, float mouseY, int button) {
        return true;
    }

    public boolean capturesMousePress(int button) {
        return false;
    }

    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        return false;
    }

    public boolean mouseReleased(Context context, float mouseX, float mouseY, int button, int modifiers) {
        return false;
    }

    public boolean mouseDragged(Context context, float mouseX, float mouseY, int button, int modifiers) {
        return false;
    }

    public boolean mouseScrolled(Context context, float mouseX, float mouseY, double amount) {
        return false;
    }

    public boolean keyPressed(Context context, KeyEvent event) {
        return false;
    }

    public boolean keyReleased(Context context, KeyEvent event) {
        return false;
    }

    public boolean charTyped(Context context, String input) {
        return false;
    }

    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return false;
    }

    public ImeBounds imeBounds() {
        return null;
    }

    public void blur(Context context) {}

    public void cancel(Context context) {}

    public ClickGuiState.ChoiceList choiceList() {
        return null;
    }

    public boolean expanded() {
        return false;
    }

    protected final void drawLabel(GuiCanvas paint, float maxWidth) {
        drawLabel(paint, setting.displayName(), maxWidth);
    }

    protected final void drawLabel(GuiCanvas paint, String label, float maxWidth) {
        drawLabel(paint, label, maxWidth, ROW_HEIGHT);
    }

    protected final void drawLabel(GuiCanvas paint, String label, float maxWidth, float rowHeight) {
        drawLabel(paint, label, maxWidth, y, rowHeight);
    }

    protected final void drawLabel(GuiCanvas paint, String label, float maxWidth, float top, float rowHeight) {
        if (maxWidth <= 0) return;
        final float size = labelSize(label, FontRenderer.Weight.REGULAR, maxWidth);
        try (final GuiCanvas.Clip clip = paint.clip(x, top, maxWidth, rowHeight)) {
            paint.text(label, x, top + FontRenderer.baseline(size, FontRenderer.Weight.REGULAR, rowHeight),
                    size, FontRenderer.Weight.REGULAR, TEXT);
        }
    }

    protected static float labelSize(String label, FontRenderer.Weight weight, float width) {
        final float advance = FontRenderer.width(label, TEXT_SIZE, weight);
        return advance > width ? Math.max(8, TEXT_SIZE * width / advance) : TEXT_SIZE;
    }

    protected static boolean hit(float mouseX, float mouseY, float left, float top, float width, float height) {
        return mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + height;
    }

    protected static void checkbox(GuiCanvas paint, float x, float y,
                                   boolean checked, boolean hovered, boolean focused) {
        checkbox(paint, x, y, checked ? 1 : 0, hovered || focused ? 1 : 0);
    }

    protected static void checkbox(GuiCanvas paint, float x, float y, float checked, float highlight) {
        float side = paint.snap(12);
        float line = Math.max(paint.pixel(), paint.snap(LINE));
        float inset = line + Math.max(paint.pixel(), paint.snap(2));
        x = paint.snap(x);
        y = paint.snap(y);
        paint.rect(x, y, side, side, CONTROL);
        paint.outline(x, y, side, side, 0, line, mix(BORDER, FOCUS, highlight));
        if (checked > 0) {
            int fill = (Math.round(255 * checked) << 24) | (ACCENT & 0x00ffffff);
            paint.rect(x + inset, y + inset, Math.max(paint.pixel(), side - 2 * inset),
                    Math.max(paint.pixel(), side - 2 * inset), fill);
        }
    }

    protected static int mix(int first, int second, float amount) {
        int alpha = Math.round(Mth.lerp(amount, first >>> 24, second >>> 24));
        int red = Math.round(Mth.lerp(amount, (first >>> 16) & 255, (second >>> 16) & 255));
        int green = Math.round(Mth.lerp(amount, (first >>> 8) & 255, (second >>> 8) & 255));
        int blue = Math.round(Mth.lerp(amount, first & 255, second & 255));
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    public record ImeBounds(float x, float y, float width, float height) {}

    public interface Context {
        void focus(SettingControl control);
        boolean focused(SettingControl control);
        void capture(SettingControl control);
        void releaseCapture(SettingControl control);
        void commit();
        AnimationManager animations();
        String clipboard();
        void clipboard(String text);

        default float snap(float value) {
            return value;
        }

        default float pixel() {
            return 1f;
        }

        default void clearFocus(SettingControl control) {
            if (focused(control)) {
                focus(null);
            }
        }
    }
}
