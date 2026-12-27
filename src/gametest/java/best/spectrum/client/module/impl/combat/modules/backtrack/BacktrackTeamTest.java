/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.UUID;

public final class BacktrackTeamTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            final GameProfile profile = new GameProfile(UUID.randomUUID(), "Other");
            context.runOnClient(client -> {
                final RemotePlayer target = new RemotePlayer(client.level, profile);
                final Scoreboard scoreboard = client.level.getScoreboard();
                final PlayerTeam own = scoreboard.addPlayerTeam("own");
                scoreboard.addPlayerToTeam(client.player.getScoreboardName(), own);
                scoreboard.addPlayerToTeam(target.getScoreboardName(), scoreboard.addPlayerTeam("other"));
                if (!BacktrackTargeting.valid(client, target, true)) {
                    throw new AssertionError("Default formatting must not merge different teams");
                }

                scoreboard.addPlayerToTeam(target.getScoreboardName(), own);
                if (BacktrackTargeting.valid(client, target, true) || !BacktrackTargeting.valid(client, target, false)) {
                    throw new AssertionError("Teammates should be excluded only when Ignore Teammates is enabled");
                }
            });
        }
    }
}
