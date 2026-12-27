/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static best.spectrum.client.proxy.SavedProxy.Type.AUTO;
import static best.spectrum.client.proxy.SavedProxy.Type.HTTP;
import static best.spectrum.client.proxy.SavedProxy.Type.SOCKS4;
import static best.spectrum.client.proxy.SavedProxy.Type.SOCKS5;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProxyProbeTest {
    @Test
    void automaticDetectionSkipsIncompatibleProtocolsInOrder() {
        final SavedProxy userId = new SavedProxy("Local", "localhost:1080", "team:user", "", AUTO, null);
        assertThrows(IllegalArgumentException.class, () -> userId.withType(HTTP));
        assertEquals(List.of(SOCKS5, SOCKS4), ProxyProbe.candidates(userId));

        final SavedProxy login = new SavedProxy("Local", "localhost:1080", "user", "password", AUTO, null);
        assertEquals(List.of(SOCKS5, HTTP), ProxyProbe.candidates(login));
    }
}
