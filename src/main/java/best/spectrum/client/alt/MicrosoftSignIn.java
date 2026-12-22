/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import com.google.common.hash.Hashing;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.netty.handler.codec.http.QueryStringDecoder;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

final class MicrosoftSignIn {
    private static final String AUTHORIZE = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();

    private MicrosoftSignIn() {
    }

    static String authorize(String clientId, Consumer<URI> openBrowser) throws IOException, InterruptedException {
        final String state = nonce();
        final String verifier = nonce();
        final String challenge = BASE64.encodeToString(Hashing.sha256().hashString(verifier, StandardCharsets.US_ASCII).asBytes());
        final CompletableFuture<String> result = new CompletableFuture<>();
        final HttpServer callback = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try {
            callback.createContext("/", exchange -> receive(exchange, state, result));
            callback.start();
            final String redirect = "http://localhost:" + callback.getAddress().getPort() + "/";
            final String parameters = "client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                    + "&redirect_uri=" + URLEncoder.encode(redirect, StandardCharsets.UTF_8);
            openBrowser.accept(URI.create(AUTHORIZE + "?" + parameters
                    + "&response_type=code&prompt=select_account&scope=XboxLive.signin%20offline_access"
                    + "&state=" + state + "&code_challenge_method=S256&code_challenge=" + challenge));

            final String code = result.get(3, TimeUnit.MINUTES);
            if (code.isBlank()) {
                throw new MinecraftAuth.Failure("Microsoft sign-in was cancelled or denied.");
            }
            return parameters + "&grant_type=authorization_code&code_verifier=" + verifier
                    + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8);
        } catch (TimeoutException timeout) {
            throw new MinecraftAuth.Failure("Microsoft sign-in timed out. Try again.");
        } catch (ExecutionException failed) {
            throw new MinecraftAuth.Failure("Could not complete Microsoft sign-in.");
        } finally {
            callback.stop(0);
        }
    }

    private static void receive(HttpExchange exchange, String state, CompletableFuture<String> result) throws IOException {
        final String code;
        try (exchange) {
            final URI uri = exchange.getRequestURI();
            final Map<String, List<String>> params = new QueryStringDecoder(uri).parameters();
            if (!"GET".equals(exchange.getRequestMethod()) || !"/".equals(uri.getPath())
                    || !List.of(state).equals(params.get("state"))) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            final List<String> codes = params.get("code");
            code = !params.containsKey("error") && codes != null && codes.size() == 1 ? codes.getFirst() : "";
            final byte[] response = "You can close this tab and return to Minecraft.".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
        }
        result.complete(code);
    }

    private static String nonce() {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return BASE64.encodeToString(bytes);
    }
}
