/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import io.netty.handler.proxy.HttpProxyHandler;
import io.netty.handler.proxy.Socks4ProxyHandler;
import io.netty.handler.proxy.Socks5ProxyHandler;
import org.junit.jupiter.api.Test;

import static best.spectrum.client.proxy.SavedProxy.Type.HTTP;
import static best.spectrum.client.proxy.SavedProxy.Type.SOCKS4;
import static best.spectrum.client.proxy.SavedProxy.Type.SOCKS5;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SavedProxyTest {
    @Test
    void residentialGatewayKeepsTargetingAndReplacesRandomRotation() {
        final SavedProxy proxy = new SavedProxy("Home", "GEO.iproyal.com:12321", "royal",
                "secret_country-de_city-berlin_forcerandom-1", HTTP, null);
        assertTrue(proxy.sticky());
        assertTrue(proxy.sessionId().matches("[a-zA-Z0-9]{8}"));
        assertEquals("secret_country-de_city-berlin_session-" + proxy.sessionId() + "_lifetime-7d", proxy.loginPassword());
        assertEquals(proxy.loginPassword(), proxy.withType(SOCKS5).loginPassword());
        assertFalse(proxy.toString().contains("secret"));
    }

    @Test
    void existingSessionIsAdoptedOnceAndRefreshDoesNotDuplicateOptions() {
        final SavedProxy proxy = new SavedProxy("USA", "us.proxy.iproyal.com:32325", "user",
                "pass_session-OldId123_lifetime-5m_streaming-1", SOCKS5, null);
        assertEquals("OldId123", proxy.sessionId());
        final SavedProxy refreshed = proxy.refresh();
        assertNotEquals(proxy.sessionId(), refreshed.sessionId());
        assertEquals("pass_streaming-1_session-" + refreshed.sessionId() + "_lifetime-7d", refreshed.loginPassword());
        assertEquals("OldId123", proxy.sessionId());
    }

    @Test
    void independentHandshakesUseTheSameProviderSessionInEitherField() {
        final SavedProxy proxy = new SavedProxy("Custom", "127.0.0.1:1080", "account-session-{session}",
                "pw:{session}", SOCKS5, null);
        final ProxyRoute route = new ProxyRoute(proxy);
        final Socks5ProxyHandler ping = assertInstanceOf(Socks5ProxyHandler.class, route.handler());
        final Socks5ProxyHandler join = assertInstanceOf(Socks5ProxyHandler.class, route.handler());
        assertNotSame(ping, join);
        assertEquals("account-session-" + proxy.sessionId(), ping.username());
        assertEquals("pw:" + proxy.sessionId(), ping.password());
        assertEquals(ping.username(), join.username());
        assertEquals(ping.password(), join.password());
        assertNotEquals(join.username(), proxy.refresh().loginUsername());
    }

    @Test
    void regularProxiesKeepLiteralCredentialsAndSupportAnonymousAccess() {
        final SavedProxy plain = new SavedProxy("", "geo.iproyal.com.example:80", "person", " p:a_ss ", HTTP, null);
        assertFalse(plain.sticky());
        assertEquals(plain.password(), plain.loginPassword());
        assertThrows(IllegalArgumentException.class, plain::refresh);
        final SavedProxy anon = new SavedProxy("", "[::1]:8080", "", "", HTTP, null);
        assertNull(assertInstanceOf(HttpProxyHandler.class, new ProxyRoute(anon).handler()).username());
        assertInstanceOf(Socks4ProxyHandler.class, new ProxyRoute(anon.withType(SOCKS4)).handler());
        assertInstanceOf(Socks5ProxyHandler.class, new ProxyRoute(anon.withType(SOCKS5)).handler());
    }

    @Test
    void rejectsMalformedInputWithoutEchoingCredentials() {
        for (final String input : new String[]{"", "example.com", ":80", "example.com:0", "[::1]:65536",
                "user:secret@example.com:80", "example.com:80:user:secret", "http://example.com:80"}) {
            final IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> new SavedProxy("", input, "", "", HTTP, null));
            assertFalse(error.getMessage().contains("secret"));
        }
    }
}
