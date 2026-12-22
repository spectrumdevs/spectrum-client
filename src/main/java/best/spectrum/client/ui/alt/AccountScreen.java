/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.alt.AltSessions;
import best.spectrum.client.alt.MinecraftAuth;
import best.spectrum.client.alt.SavedAlt;
import com.mojang.blaze3d.Blaze3D;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

abstract class AccountScreen extends Screen {
    static final int GRAY = 0xFFA0A0A0;
    static final int GREEN = 0xFF55FF55;
    static final int RED = 0xFFFF5555;
    static final int GOLD = 0xFFFFAA00;
    private Thread worker;
    private String status = "";
    private int color;

    AccountScreen(String title) {
        super(Component.literal(title));
    }

    final Button button(String text, int x, int y, int width, Runnable action) {
        return button(Component.literal(text), x, y, width, action);
    }

    final Button button(Component text, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(text, button -> action.run()).bounds(x, y, width, 20).build());
    }

    final void status(String message, int color) {
        this.status = message;
        this.color = color;
        scheduleNarration();
    }

    @Override
    public Component getNarrationMessage() {
        return status.isEmpty() ? title : title.copy().append(". ").append(status);
    }

    final void drawStatus(GuiGraphicsExtractor graphics, int y) {
        final List<FormattedCharSequence> lines = font.split(Component.literal(status), width - 18);
        for (final FormattedCharSequence line : lines) {
            graphics.centeredText(font, line, width / 2, y, color);
            y += font.lineHeight + 1;
        }
    }

    final boolean busy() {
        return worker != null;
    }

    final void openFolder(Path directory) {
        try {
            Files.createDirectories(directory);
            Blaze3D.openPath(directory);
        } catch (IOException | RuntimeException failure) {
            status("Could not open the folder.", RED);
        }
    }

    final <T> void runTask(String progress, String failure, Callable<T> work, Consumer<T> finish) {
        if (busy()) return;
        status(progress, GRAY);
        clearFocus();
        disableWidgets();
        worker = Thread.startVirtualThread(() -> {
            final Thread task = Thread.currentThread();
            try {
                final T result = work.call();
                screenExecutor.execute(() -> {
                    if (worker != task) return;
                    worker = null;
                    try {
                        finish.accept(result);
                    } catch (RuntimeException error) {
                        failed("Could not switch sessions. Return to the title screen.");
                    }
                });
            } catch (Exception error) {
                final String message = error instanceof MinecraftAuth.Failure ? error.getMessage() : failure;
                screenExecutor.execute(() -> {
                    if (worker != task) return;
                    worker = null;
                    failed(message);
                });
            }
        });
    }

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

    void failed(String message) {
        status(message, RED);
        rebuildWidgets();
    }

    @Override
    public void removed() {
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
        super.removed();
    }

    static AltSessions.Prepared prepare(SavedAlt account) throws IOException {
        return AltSessions.prepare(account.username(), account.uuid(), account.credentials().accessToken());
    }
}
