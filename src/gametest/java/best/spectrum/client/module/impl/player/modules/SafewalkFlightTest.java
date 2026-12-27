/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.movement.modules.Flight;
import best.spectrum.client.module.setting.BooleanSetting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;

public final class SafewalkFlightTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            context.runOnClient(client -> {
                final LocalPlayer player = client.player;
                final ModuleManager modules = ModuleManager.getInstance();
                final Safewalk safewalk = modules.find(Safewalk.class).orElseThrow();
                final Flight flight = modules.find(Flight.class).orElseThrow();
                final BooleanSetting sneakOnly = (BooleanSetting) safewalk.groups().stream()
                        .flatMap(group -> group.settings().stream())
                        .filter(setting -> setting.id().equals("sneak-only")).findFirst().orElseThrow();
                sneakOnly.set(true);
                modules.setEnabled(safewalk, true);
                client.options.keyShift.setDown(true);
                try {
                    player.input.tick();
                    if (player.input.keyPresses.shift()) {
                        throw new AssertionError("Safewalk should consume sneak while walking");
                    }

                    modules.setEnabled(flight, true);
                    final double height = player.getY() + 2;
                    player.setPos(player.getX(), height, player.getZ());
                    player.setOnGround(false);
                    player.aiStep();
                    if (!player.input.keyPresses.shift() || player.getY() >= height) {
                        throw new AssertionError("Holding sneak should descend in Velocity Flight with Safewalk");
                    }
                } finally {
                    client.options.keyShift.setDown(false);
                    modules.setEnabled(flight, false);
                    modules.setEnabled(safewalk, false);
                    sneakOnly.set(false);
                }
            });
        }
    }
}
