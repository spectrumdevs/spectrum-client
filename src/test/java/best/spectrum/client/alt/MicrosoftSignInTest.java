/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import io.netty.handler.codec.http.QueryStringDecoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 10, unit = TimeUnit.SECONDS)
class MicrosoftSignInTest {
    @Test
    void acceptsOnlyTheExpectedCallbackAndBindsTheGrantToThePkceChallenge() throws Exception {
        final AtomicReference<String> challenge = new AtomicReference<>();
        final String form = MicrosoftSignIn.authorize("spectrum", uri -> {
            assertEquals("login.microsoftonline.com", uri.getHost());
            final Map<String, List<String>> request = new QueryStringDecoder(uri).parameters();
            assertEquals(List.of("S256"), request.get("code_challenge_method"));
            assertFalse(request.containsKey("code_verifier"));
            challenge.set(request.get("code_challenge").getFirst());
            final String redirect = request.get("redirect_uri").getFirst();
            assertEquals("localhost", URI.create(redirect).getHost());
            assertEquals(400, send(redirect + "?state=wrong&code=wrong"));
            assertEquals(200, send(redirect + "?state=" + request.get("state").getFirst() + "&code=abc%2Bdef"));
        });

        final Map<String, List<String>> grant = new QueryStringDecoder("/?" + form).parameters();
        assertEquals(List.of("abc+def"), grant.get("code"));
        assertEquals(List.of("authorization_code"), grant.get("grant_type"));
        assertEquals(List.of("spectrum"), grant.get("client_id"));
        final byte[] verifier = grant.get("code_verifier").getFirst().getBytes(StandardCharsets.US_ASCII);
        assertEquals(challenge.get(), Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier)));
    }

    @Test
    void reportsDenialAndClosesCallbackListener() {
        final AtomicReference<String> redirect = new AtomicReference<>();
        final MinecraftAuth.Failure failure = assertThrows(MinecraftAuth.Failure.class,
                () -> MicrosoftSignIn.authorize("spectrum", uri -> {
                    final Map<String, List<String>> request = new QueryStringDecoder(uri).parameters();
                    redirect.set(request.get("redirect_uri").getFirst());
                    assertEquals(200, send(redirect.get() + "?error=access_denied&state=" + request.get("state").getFirst()));
                }));
        assertTrue(failure.getMessage().contains("denied"));
        try (final HttpClient http = HttpClient.newHttpClient()) {
            final HttpRequest retry = HttpRequest.newBuilder(URI.create(redirect.get())).GET().build();
            assertThrows(ConnectException.class, () -> http.send(retry, HttpResponse.BodyHandlers.discarding()));
        }
    }

    private static int send(String uri) {
        try (final HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(URI.create(uri)).GET().build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException | InterruptedException error) {
            throw new AssertionError(error);
        }
    }
}
