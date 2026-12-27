/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.alt;

import best.spectrum.client.alt.AltManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.CommonComponents;

final class ImportScreen extends AccountScreen {
    private final AltManagerScreen parent;

    ImportScreen(AltManagerScreen parent) {
        super("Import Accounts");
        this.parent = parent;
    }

    @Override
    protected void init() {
        final int x = width / 2 - 100;
        final int y = height / 2 + 5;
        button("Open Imports Folder", x, y, 200, () -> openFolder(parent.accounts.imports()));
        button("Import", x, y + 24, 98, () -> runTask("Importing accounts...", "Could not import accounts.",
                parent.manager::importAccounts, this::finish));
        button(CommonComponents.GUI_CANCEL, x + 102, y + 24, 98, this::onClose);
    }

    private void finish(AltManager.ImportResult result) {
        if (result.added() == 0 && result.updated() == 0) {
            failed(result.skipped() == 0 ? "No accounts found in the imports folder."
                    : "No accounts imported. Skipped " + result.skipped() + ".");
            return;
        }
        parent.show("Added " + result.added() + (result.updated() == 0 ? "" : " · Updated " + result.updated())
                + (result.pending() == 0 ? "" : " · Unverified " + result.pending())
                + (result.skipped() == 0 ? "" : " · Skipped " + result.skipped()), GREEN);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        final int y = height / 2;
        graphics.centeredText(font, title, width / 2, y - 67, -1);
        graphics.centeredText(font, "Place launcher JSON files or token lists (.txt)", width / 2, y - 43, GRAY);
        graphics.centeredText(font, "in the imports folder, then select Import.", width / 2, y - 31, GRAY);
        graphics.centeredText(font, "Use one token per line. Keep these files private.", width / 2, y - 15, -1);
        drawStatus(graphics, y + 60);
    }

    @Override
    public void onClose() {
        parent.show("", GRAY);
    }
}
