/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import net.minecraft.client.input.KeyEvent;

import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;

public final class ActionButton extends SettingControl {
    private final String label;
    private final String confirmation;
    private final Runnable action;
    private boolean pressed;
    private boolean confirming;

    public ActionButton(String label, Runnable action) {
        this(label, null, action);
    }

    public ActionButton(String label, String confirmation, Runnable action) {
        super(null);
        this.label = label;
        this.confirmation = confirmation;
        this.action = action;
    }

    @Override
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        final boolean hovered = contains(mouseX, mouseY);
        final float progress = context.animations().animate(this, hovered || context.focused(this), Motion.STANDARD);
        final float height = paint.snap(CONTROL_HEIGHT);
        final float top = y + paint.snap((ROW_HEIGHT - height) / 2);
        paint.rect(x, top, width, height, pressed && hovered ? BORDER : mix(CONTROL, 0xb134628c, progress));
        paint.outline(x, top, width, height, 0, paint.pixel(), mix(BORDER, FOCUS, progress));
        final String caption = confirming ? confirmation : label;
        final float size = labelSize(caption, Weight.MEDIUM, width - 8);
        paint.text(caption, x + (width - FontRenderer.width(caption, size, Weight.MEDIUM)) / 2,
                top + FontRenderer.baseline(size, Weight.MEDIUM, height), size, Weight.MEDIUM, TEXT);
    }

    @Override
    public boolean mousePressed(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != MOUSE_BUTTON_LEFT || !contains(mouseX, mouseY)) return false;
        context.focus(this);
        context.capture(this);
        pressed = true;
        return true;
    }

    @Override
    public boolean mouseReleased(Context context, float mouseX, float mouseY, int button, int modifiers) {
        if (button != MOUSE_BUTTON_LEFT || !pressed) return false;
        pressed = false;
        context.releaseCapture(this);
        if (contains(mouseX, mouseY)) {
            activate();
        }
        return true;
    }

    @Override
    public boolean keyPressed(Context context, KeyEvent event) {
        if (event.isEscape() && confirming) {
            confirming = false;
            return true;
        }
        if (!event.isSelection()) return false;
        if (!event.repeat()) {
            activate();
        }
        return true;
    }

    private void activate() {
        if (confirmation != null && !confirming) {
            confirming = true;
            return;
        }
        confirming = false;
        action.run();
    }

    @Override
    public void blur(Context context) {
        confirming = false;
    }

    @Override
    public void cancel(Context context) {
        confirming = false;
        pressed = false;
        context.releaseCapture(this);
    }
}
