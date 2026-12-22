/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AntiBotTest {
    @Test
    void ignoresNpcProfilesEvenWhileListedButKeepsNickedPlayers() {
        assertTrue(AntiBot.isNpcProfile(UUID.fromString("00000000-0000-2000-8000-000000000000"), 0, true));
        assertTrue(AntiBot.isNpcProfile(UUID.fromString("00000000-0000-3000-8000-000000000000"), 0, true));
        assertFalse(AntiBot.isNpcProfile(UUID.fromString("00000000-0000-1000-8000-000000000000"), 40, true));
    }

    @Test
    void allowsPlayerInfoToArriveAfterSpawn() {
        final UUID id = UUID.randomUUID();
        assertFalse(AntiBot.isNpcProfile(id, 19, false));
        assertTrue(AntiBot.isNpcProfile(id, 20, false));
        assertFalse(AntiBot.isNpcProfile(id, 20, true));
    }

    @Test
    void recognizesFormattedShopLabelsWithoutMatchingPlayerNames() {
        assertTrue(AntiBot.isNpcLabel(Component.literal("§bITEM SHOP")));
        assertTrue(AntiBot.isNpcLabel(Component.literal("TEAM UPGRADES")));
        assertTrue(AntiBot.isNpcLabel(Component.literal("SOLO UPGRADES")));
        assertTrue(AntiBot.isNpcLabel(Component.literal("§e[NPC] Shopkeeper")));
        assertFalse(AntiBot.isNpcLabel(Component.literal("§cR §fNPC_Shopkeeper")));
        assertFalse(AntiBot.isNpcLabel(null));
    }
}
