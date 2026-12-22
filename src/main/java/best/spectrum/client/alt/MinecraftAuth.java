/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.util.UndashedUuid;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public class MinecraftAuth {
    private static final String SERVICES = "https://api.minecraftservices.com";
    private static final String PROFILE = SERVICES + "/minecraft/profile";
    private static final String MICROSOFT_TOKEN = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_]{3,16}");
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public static boolean validName(String name) {
        return NAME.matcher(name).matches();
    }

    SavedAlt authenticate(Credentials login, boolean forceRefresh) throws IOException, InterruptedException {
        if (!forceRefresh && !login.accessToken().isEmpty()) {
            try {
                return profile(login, expiry(login.accessToken()));
            } catch (Rejected rejected) {
                if (!login.canRefresh()) {
                    throw rejected;
                }
            }
        }
        if (!login.canRefresh()) {
            throw new Failure("Add a new access token for this account.");
        }
        return refresh(login);
    }

    private SavedAlt profile(Credentials login, long expiresAt) throws IOException, InterruptedException {
        final Reply reply = send(authorized(PROFILE, login.accessToken()).GET());
        if (reply.status == 401) {
            throw new Rejected("Invalid or expired Minecraft access token.");
        }
        if (reply.status == 404) {
            throw new Failure("This account has no Minecraft profile.");
        }
        final JsonObject profile = reply.requireSuccess("Minecraft profile lookup");
        final String username = required(profile, "name");
        final UUID id = UndashedUuid.fromStringLenient(required(profile, "id"));
        return new SavedAlt(UUID.randomUUID().toString(), username, id, login, expiresAt, false, null);
    }

    SavedAlt browserLogin(String clientId, Consumer<URI> openBrowser) throws IOException, InterruptedException {
        final String form = MicrosoftSignIn.authorize(clientId, openBrowser);
        final JsonObject grant = microsoftToken(MICROSOFT_TOKEN, form);
        final Credentials login = new Credentials("", required(grant, "refresh_token"), clientId, false, "Microsoft");
        return exchangeForMinecraft(grant, login);
    }

    private SavedAlt refresh(Credentials login) throws IOException, InterruptedException {
        final boolean desktop = login.clientId().equals(Credentials.LEGACY_CLIENT_ID);
        final String endpoint = login.liveAuth() ? "https://login.live.com/oauth20_token.srf" : MICROSOFT_TOKEN;
        String form = "client_id=" + encode(desktop ? "00000000402B5328" : login.clientId())
                + "&grant_type=refresh_token&refresh_token=" + encode(login.refreshToken());
        if (desktop) {
            form += "&redirect_uri=" + encode("https://login.live.com/oauth20_desktop.srf")
                    + "&scope=" + encode("service::user.auth.xboxlive.com::MBI_SSL");
        } else if (login.liveAuth()) {
            form += "&scope=" + encode("offline_access xboxlive.signin xboxlive.offline_access");
        }
        return exchangeForMinecraft(microsoftToken(endpoint, form), login);
    }

    private JsonObject microsoftToken(String endpoint, String form) throws IOException, InterruptedException {
        final Reply reply = send(HttpRequest.newBuilder(URI.create(endpoint))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)));
        if (reply.status == 400 && "invalid_grant".equals(value(reply.body, "error"))) {
            throw new Rejected("Microsoft rejected the sign-in. Please sign in again.");
        }
        return reply.requireSuccess("Microsoft sign-in");
    }

    private SavedAlt exchangeForMinecraft(JsonObject microsoft, Credentials login) throws IOException, InterruptedException {
        final boolean desktop = login.clientId().equals(Credentials.LEGACY_CLIENT_ID);
        final String rotated = value(microsoft, "refresh_token");

        final JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", (desktop ? "t=" : "d=") + required(microsoft, "access_token"));
        final JsonObject xbox = exchange("https://user.auth.xboxlive.com/user/authenticate",
                "http://auth.xboxlive.com", properties);

        final JsonObject authorization = new JsonObject();
        authorization.addProperty("SandboxId", "RETAIL");
        final JsonArray tokens = new JsonArray();
        tokens.add(required(xbox, "Token"));
        authorization.add("UserTokens", tokens);
        final JsonObject xsts = exchange("https://xsts.auth.xboxlive.com/xsts/authorize",
                "rp://api.minecraftservices.com/", authorization);
        final String hash = required(xbox.getAsJsonObject("DisplayClaims").getAsJsonArray("xui")
                .get(0).getAsJsonObject(), "uhs");

        final JsonObject identity = new JsonObject();
        identity.addProperty("identityToken", "XBL3.0 x=" + hash + ";" + required(xsts, "Token"));
        final JsonObject minecraft = post(SERVICES + "/authentication/login_with_xbox", identity, "Minecraft sign-in");
        final String access = required(minecraft, "access_token");
        final long expiresAt = minecraft.has("expires_in")
                ? Instant.now().getEpochSecond() + minecraft.get("expires_in").getAsLong() : expiry(access);
        return profile(new Credentials(access, rotated.isBlank() ? login.refreshToken() : rotated,
                login.clientId(), login.liveAuth(), login.source()), expiresAt);
    }

    private JsonObject exchange(String endpoint, String relyingParty, JsonObject properties)
            throws IOException, InterruptedException {
        final JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", relyingParty);
        body.addProperty("TokenType", "JWT");
        return post(endpoint, body, "Xbox sign-in");
    }

    private JsonObject post(String endpoint, JsonObject body, String operation) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(endpoint)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))).requireSuccess(operation);
    }

    SavedAlt rename(SavedAlt account, String name) throws IOException, InterruptedException {
        if (!validName(name)) {
            throw new Failure("Use 3–16 letters, numbers or underscores.");
        }
        final Reply reply = send(authorized(PROFILE + "/name/" + name, account.credentials().accessToken())
                .header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.noBody()));
        if (reply.status == 403) {
            final JsonObject details = reply.body.getAsJsonObject("details");
            throw new Failure(switch (value(details, "status")) {
                case "DUPLICATE" -> "That name is already taken.";
                case "NOT_ALLOWED" -> "That name is not allowed.";
                default -> "Name changes are unavailable or on cooldown.";
            });
        }
        final JsonObject profile = reply.requireSuccess("Name change");
        if (profile.has("id") && !account.uuid().equals(UndashedUuid.fromStringLenient(required(profile, "id")))) {
            throw new Failure("Minecraft returned a different account.");
        }
        return account.renamed(profile.has("name") ? required(profile, "name") : name);
    }

    void uploadSkin(SavedAlt account, byte[] png, boolean slim) throws IOException, InterruptedException {
        final String boundary = "SpectrumSkin" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n"
                + (slim ? "slim" : "classic") + "\r\n--" + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\""
                + "\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(png);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        send(authorized(PROFILE + "/skins", account.credentials().accessToken())
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))).requireSuccess("Skin change");
    }

    private static HttpRequest.Builder authorized(String endpoint, String token) {
        return HttpRequest.newBuilder(URI.create(endpoint)).header("Authorization", "Bearer " + token);
    }

    Reply send(HttpRequest.Builder request) throws IOException, InterruptedException {
        final HttpResponse<String> response = CLIENT.send(request.timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json").build(), HttpResponse.BodyHandlers.ofString());
        try {
            return new Reply(response.statusCode(), JsonParser.parseString(response.body()).getAsJsonObject());
        } catch (RuntimeException malformed) {
            return new Reply(response.statusCode(), new JsonObject());
        }
    }

    static long expiry(String token) {
        try {
            final String payload = token.split("\\.", 3)[1];
            final byte[] bytes = Base64.getUrlDecoder().decode(payload);
            return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject().get("exp").getAsLong();
        } catch (RuntimeException unknown) {
            return 0;
        }
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static String value(JsonObject json, String key) {
        return json != null && json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : "";
    }

    private static String required(JsonObject json, String key) throws Failure {
        final String result = value(json, key);
        if (result.isBlank()) {
            throw new Failure("Incomplete response from the sign-in service.");
        }
        return result;
    }

    record Reply(int status, JsonObject body) {
        JsonObject requireSuccess(String operation) throws Failure {
            if (status >= 200 && status < 300) return body;
            throw new Failure(switch (status) {
                case 401 -> "Sign in again to continue.";
                case 429 -> "Too many requests. Try again later.";
                default -> operation + " failed (HTTP " + status + ").";
            });
        }

        @Override
        public String toString() {
            return "Reply[status=" + status + "]";
        }
    }

    // Only fixed messages may reach the UI. Service responses can include credentials.
    public static class Failure extends IOException {
        Failure(String message) {
            super(message);
        }
    }

    static final class Rejected extends Failure {
        Rejected(String message) {
            super(message);
        }
    }
}
