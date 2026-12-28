/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.Teams;
import best.spectrum.client.util.chat.TeamName;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

final class AuraTeams {
    private AuraTeams() {
    }

    static boolean isTeammate(Player player, Entity target, Teams mode) {
        if (mode == Teams.NONE) return false;
        if (player.isAlliedTo(target)) return true;

        return mode == Teams.HYPIXEL && target instanceof Player other
                && TeamName.of(player).matches(TeamName.of(other));
    }
}
