/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftAuthTest {
    private static final String PROFILE = """
            {"id":"0123456789abcdef0123456789abcdef","name":"Oak"}
            """;
    private final Queue<MinecraftAuth.Reply> replies = new ArrayDeque<>();
    private final List<HttpRequest> requests = new ArrayList<>();
    private final MinecraftAuth auth = new MinecraftAuth() {
        @Override
        Reply send(HttpRequest.Builder request) {
            requests.add(request.build());
            return replies.remove();
        }
    };

    @Test
    void verifiesAccessTokenBeforeUsingProfileAndOnlyDecodesExpiryForDisplay() throws Exception {
        reply(200, PROFILE);
        final String token = "test.eyJleHAiOjEyMzR9.signature";
        final SavedAlt verified = auth.authenticate(Credentials.token(token, "Manual"), false);

        assertEquals("Oak", verified.username());
        assertEquals(UUID.fromString("01234567-89ab-cdef-0123-456789abcdef"), verified.uuid());
        assertEquals(1234L, verified.expiresAt());
        assertEquals("https://api.minecraftservices.com/minecraft/profile", requests.getFirst().uri().toString());
        assertEquals("Bearer " + token, requests.getFirst().headers().firstValue("Authorization").orElseThrow());
        assertFalse(verified.toString().contains(token));
        assertEquals(0, MinecraftAuth.expiry("unknown"));
    }

    @Test
    void rejectedAccessTokenFallsBackToMicrosoftAndKeepsRotatedCredentials() throws Exception {
        reply(401, "{}");
        exchange();
        final SavedAlt verified = auth.authenticate(new Credentials("expired", "first", "id", false, "Manual"), false);

        assertEquals("login.microsoftonline.com", requests.get(1).uri().getHost());
        assertEquals("Bearer new-token", requests.getLast().headers().firstValue("Authorization").orElseThrow());
        assertEquals("rotated", verified.credentials().refreshToken());
        assertFalse(verified.toString().contains("rotated"));
        assertTrue(replies.isEmpty());
    }

    @Test
    void explicitRefreshUsesLiveEndpointEvenWithAnAccessToken() throws Exception {
        exchange();
        auth.authenticate(new Credentials("valid", "first", "id", true, "Manual"), true);
        assertEquals("login.live.com", requests.getFirst().uri().getHost());
        assertEquals("POST", requests.getFirst().method());
    }

    @Test
    void manualRefreshWithoutClientIdUsesLegacyDesktopGrant() throws Exception {
        exchange();
        final SavedAlt verified = auth.authenticate(Credentials.manualRefresh("first", " ", false), false);

        assertEquals("login.live.com", requests.getFirst().uri().getHost());
        assertEquals(new Credentials("new-token", "rotated", Credentials.LEGACY_CLIENT_ID, true, "Manual"),
                verified.credentials());
        assertEquals(new Credentials("", "first", "custom", false, "Manual"),
                Credentials.manualRefresh("first", "custom", false));
    }

    @Test
    void distinguishesInvalidCredentialsFromTransientErrorsWithoutEchoingTheResponse() {
        final Credentials login = Credentials.token("synthetic", "Manual");
        reply(503, "{\"errorMessage\":\"synthetic\"}");
        final MinecraftAuth.Failure outage = assertThrows(MinecraftAuth.Failure.class,
                () -> auth.authenticate(login, false));
        assertFalse(outage instanceof MinecraftAuth.Rejected);
        assertFalse(outage.getMessage().contains("synthetic"));
        reply(401, "{}");
        assertThrows(MinecraftAuth.Rejected.class, () -> auth.authenticate(login, false));
        reply(400, "{\"error\":\"invalid_grant\"}");
        assertThrows(MinecraftAuth.Rejected.class, () ->
                auth.authenticate(new Credentials("", "token", "id", false, "Manual"), true));
    }

    @Test
    void validatesNameBeforeSubmittingAndRejectsAnUnexpectedProfile() throws Exception {
        reply(200, PROFILE);
        final SavedAlt verified = auth.authenticate(Credentials.token("test", "Manual"), false);
        assertThrows(MinecraftAuth.Failure.class, () -> auth.rename(verified, "bad/name"));
        assertEquals(1, requests.size());
        reply(200, "{\"name\":\"Pine\",\"id\":\"0123456789abcdef0123456789abcdee\"}");
        assertThrows(MinecraftAuth.Failure.class, () -> auth.rename(verified, "Pine"));
        reply(200, "{\"name\":\"Pine\"}");
        assertEquals("Pine", auth.rename(verified, "Pine").username());
        assertEquals("PUT", requests.getLast().method());
    }

    private void exchange() {
        reply(200, "{\"access_token\":\"msa\",\"refresh_token\":\"rotated\"}");
        reply(200, "{\"Token\":\"xbox\",\"DisplayClaims\":{\"xui\":[{\"uhs\":\"name\"}]}}");
        reply(200, "{\"Token\":\"xsts\"}");
        reply(200, "{\"access_token\":\"new-token\",\"expires_in\":3600}");
        reply(200, PROFILE);
    }

    private void reply(int status, String body) {
        replies.add(new MinecraftAuth.Reply(status, JsonParser.parseString(body).getAsJsonObject()));
    }
}
