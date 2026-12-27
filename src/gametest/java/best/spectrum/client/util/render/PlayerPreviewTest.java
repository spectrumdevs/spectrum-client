/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.model.geom.EntityModelSet;

import java.util.UUID;

public final class PlayerPreviewTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            final PlayerRenderer renderer = new PlayerRenderer();
            final EntityModelSet models = client.getEntityModels();
            final GameProfile first = new GameProfile(UUID.randomUUID(), "First");
            final GameProfile second = new GameProfile(UUID.randomUUID(), "Second");
            final PlayerSkinWidget original = renderer.preview(client, models, first);
            if (renderer.preview(client, models, first) != original) {
                throw new AssertionError("An unchanged profile should reuse its preview");
            }
            final PlayerSkinWidget switched = renderer.preview(client, models, second);
            if (switched == original || renderer.preview(client, models, first) == switched) {
                throw new AssertionError("Switching and restoring profiles must refresh the preview");
            }
        });
    }
}
