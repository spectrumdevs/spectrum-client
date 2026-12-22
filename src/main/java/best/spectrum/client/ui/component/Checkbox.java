/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;

final class Checkbox extends SettingControl {
    private final BooleanSetting value;
    private final Object highlight = new Object();
    private float measuredWidth = -1;
    private int fontRevision;
    private String firstLine;
    private String secondLine;

    Checkbox(BooleanSetting value) {
        super(value);
        this.value = value;
    }

    @Override
    public float height() {
        if (width != measuredWidth || fontRevision != FontRenderer.revision()) {
            measuredWidth = width;
            fontRevision = FontRenderer.revision();
            final String label = value.displayName();
            firstLine = label;
            secondLine = null;
            if (FontRenderer.width(label, TEXT_SIZE, Weight.REGULAR) > width - 18) {
                final int split = label.lastIndexOf(' ', label.length() / 2);
                if (split > 0) {
                    firstLine = label.substring(0, split);
                    secondLine = label.substring(split + 1);
                }
            }
        }
        return secondLine == null ? ROW_HEIGHT : 2 * FontRenderer.scaledSize(TEXT_SIZE) + 6;
    }

    @Override
    public float focusY() {
        return y + height() / 2;
    }

    @Override
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        boolean hovered = contains(mouseX, mouseY);
        float side = paint.snap(12);
        float checkX = x + width - side;
        float checkY = focusY() - side / 2;
        float labelWidth = width - side - 6;
        if (secondLine == null) {
            drawLabel(paint, labelWidth);
        } else {
            final float line = height() / 2;
            drawLabel(paint, firstLine, labelWidth, y, line);
            drawLabel(paint, secondLine, labelWidth, y + line, line);
        }
        float checked = context.animations().animate(this, value.get(), Motion.STANDARD);
        float border = context.animations().animate(highlight, hovered || context.focused(this), Motion.HOVER_COLOR);
        checkbox(paint, checkX, checkY, checked, border);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !contains(mouseX, mouseY)) return false;
        context.focus(this);
        toggle(context);
        return true;
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        if (event.key() != InputConstants.KEY_SPACE) return false;
        if (!event.repeat()) {
            toggle(context);
        }
        return true;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        // Space follows the consumed toggle key event as a separate SDL text event.
        return input.equals(" ");
    }

    private void toggle(Context context) {
        boolean next = !value.get();
        if (!value.isValid(next)) return;
        value.set(next);
        context.commit();
    }
}
