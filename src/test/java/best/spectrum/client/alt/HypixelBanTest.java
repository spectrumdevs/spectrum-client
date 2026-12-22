/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HypixelBanTest {
    @Test
    void countsDownFormattedTemporaryBansAndRecognizesPermanentBans() {
        final HypixelBan ban = HypixelBan.parse(
                "§cYou are temporarily banned for §f1d 2h 3m 4s§r from this server!\nReason: Test", 100).orElseThrow();
        assertEquals(93884, ban.unbanAtEpochSeconds());
        assertEquals("Hypixel: unban in 1d 2h 3m 3s", ban.label(101));
        assertEquals("Hypixel: ban expired", ban.label(93884));
        assertEquals(0, HypixelBan.parse("You are permanently banned from this server!", 100)
                .orElseThrow().unbanAtEpochSeconds());
    }

    @Test
    void rejectsLookalikesAndMalformedDisconnects() {
        assertTrue(HypixelBan.isHypixel("MC.HYPIXEL.NET."));
        assertTrue(HypixelBan.isHypixel("hypixel.net"));
        assertFalse(HypixelBan.isHypixel("fakehypixel.net"));
        assertFalse(HypixelBan.isHypixel("hypixel.net.invalid"));
        assertTrue(HypixelBan.parse("Disconnected", 0).isEmpty());
        assertTrue(HypixelBan.parse("You are temporarily banned for 999999999999999999d from this server!", 0).isEmpty());
    }
}
