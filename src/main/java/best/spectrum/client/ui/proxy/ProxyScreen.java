/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.proxy;

import best.spectrum.client.config.ProxyManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.concurrent.Callable;

abstract class ProxyScreen extends Screen {
    static final int GRAY = 0xFFA0A0A0;
    static final int GREEN = 0xFF55FF55;
    static final int RED = 0xFFFF5555;
    final ProxyManager manager = ProxyManager.getInstance();
    private Thread worker;
    private String status = "";
    private int color;

    ProxyScreen(String title) {
        super(Component.literal(title));
    }

    final Button button(Component text, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(text, button -> action.run()).bounds(x, y, width, 20).build());
    }

    final void status(String message, int color) {
        if (status.equals(message) && this.color == color) return;
        this.status = message;
        this.color = color;
        scheduleNarration();
    }

    @Override
    public Component getNarrationMessage() {
        return status.isEmpty() ? title : title.copy().append(". ").append(status);
    }

    final void drawStatus(GuiGraphicsExtractor graphics, int y) {
        for (final FormattedCharSequence line : font.split(Component.literal(status), width - 18)) {
            graphics.centeredText(font, line, width / 2, y, color);
            y += font.lineHeight + 1;
        }
    }

    final boolean busy() {
        return worker != null;
    }

    final void runTask(String progress, String failure, Callable<String> action) {
        if (busy()) return;
        status(progress, GRAY);
        clearFocus();
        disableWidgets();
        worker = Thread.startVirtualThread(() -> {
            final Thread task = Thread.currentThread();
            try {
                final String message = action.call();
                screenExecutor.execute(() -> {
                    if (worker != task) return;
                    worker = null;
                    succeeded(message);
                });
            } catch (Exception error) {
                final String message = error instanceof IllegalArgumentException ? error.getMessage() : failure;
                screenExecutor.execute(() -> {
                    if (worker != task) return;
                    worker = null;
                    status(message, RED);
                    rebuildWidgets();
                });
            }
        });
    }

    abstract void succeeded(String message);

    private void disableWidgets() {
        for (final GuiEventListener child : children()) {
            if (child instanceof AbstractWidget widget && !widget.getMessage().equals(CommonComponents.GUI_CANCEL)) {
                widget.active = false;
            }
        }
    }

    @Override
    protected void repositionElements() {
        super.repositionElements();
        if (busy()) {
            disableWidgets();
        }
    }

    @Override
    public void removed() {
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        super.removed();
    }
}
