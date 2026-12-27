/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import io.netty.handler.codec.http.QueryStringDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class AltImporter {
    private static final Gson GSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private static final String OFFICIAL_CLIENT_ID = "00000000402B5328";
    private static final String GDL_CLIENT_ID = "b9336bf8-c6bb-4344-aabe-63d0bfa8db2e";
    private static final Pattern ACCESS_TOKEN = Pattern.compile("(?:[\\w=-]+\\.){2}[\\w=-]+");
    private static final Pattern LIVE_TOKEN = Pattern.compile("(?:(\\w{3,16})\\s*:\\s*)?([^\\s:]{100,})");
    private static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
    private final List<Credentials> entries = new ArrayList<>();
    private int skipped;

    private AltImporter() {
    }

    public static Result scan(Path directory) throws IOException {
        Files.createDirectories(directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected an imports directory.");
        }

        final AltImporter importer = new AltImporter();
        try (final Stream<Path> paths = Files.walk(directory)) {
            paths.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                    .sorted().forEach(importer::read);
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
        return new Result(List.copyOf(importer.entries), importer.skipped);
    }

    private void read(Path file) {
        final String source = file.getFileName().toString();
        final String name = source.toLowerCase(Locale.ROOT);
        if (!name.endsWith(".json") && !name.endsWith(".txt")) return;

        try (final InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            final byte[] bytes = input.readNBytes(MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) {
                skipped++;
                return;
            }
            final String content = new String(bytes, StandardCharsets.UTF_8);
            if (name.endsWith(".json")) {
                readJson(GSON.fromJson(content, JsonElement.class), source);
            } else {
                final String text = content.startsWith("\uFEFF") ? content.substring(1) : content;
                text.lines().map(String::strip).forEach(line -> readLine(line, source));
            }
        } catch (IOException | JsonParseException failure) {
            skipped++;
        }
    }

    private void readLine(String line, String source) {
        if (line.isEmpty() || line.startsWith("#")) return;
        if (ACCESS_TOKEN.matcher(line).matches()) {
            entries.add(Credentials.token(line, source));
            return;
        }

        // A username prefix is a hint only. The profile lookup determines the account.
        final Matcher match = LIVE_TOKEN.matcher(line);
        if (match.matches() && match.group(2).chars().filter(c -> c == '.').count() >= 3) {
            entries.add(new Credentials("", match.group(2), Credentials.LEGACY_CLIENT_ID, true, source, match.group(1)));
        } else {
            skipped++;
        }
    }

    private void readJson(JsonElement root, String source) {
        final JsonElement accounts = root instanceof JsonObject object ? object.get("accounts") : null;
        if (accounts instanceof JsonArray array) {
            for (final JsonElement account : array) {
                readAccount(account, source);
            }
        } else if (accounts instanceof JsonObject map) {
            final String client = root.getAsJsonObject().has("activeAccountLocalId") ? OFFICIAL_CLIENT_ID : GDL_CLIENT_ID;
            for (final JsonElement account : map.asMap().values()) {
                add(value(account, "accessToken"), value(account, "refreshToken"), client, true, source);
            }
        } else {
            skipped++;
        }
    }

    private void readAccount(JsonElement account, String source) {
        final String access = first(value(account, "ygg", "token"), value(account, "accessToken"),
                value(account, "auth", "mcToken"));
        final String refresh = first(value(account, "msa", "refresh_token"),
                value(account, "msa", "extra", "refresh_token"), value(account, "auth", "refreshToken"),
                value(account, "refreshToken"));
        String client = first(value(account, "msa-client-id"), value(account, "clientId"));
        boolean live = account instanceof JsonObject object && object.get("liveAuth") instanceof JsonPrimitive flag
                && flag.isBoolean() && flag.getAsBoolean();
        final String uri = value(account, "auth", "openUri");
        if (!uri.isBlank()) {
            try {
                final URI login = URI.create(uri);
                live = "login.live.com".equalsIgnoreCase(login.getHost());
                if (client.isBlank()) {
                    client = new QueryStringDecoder(login).parameters().getOrDefault("client_id", List.of("")).getFirst();
                }
            } catch (IllegalArgumentException ignored) {
                // A broken launcher URI need not invalidate an access token.
            }
        }
        add(access, refresh, client, live, source);
    }

    private void add(String access, String refresh, String client, boolean live, String source) {
        if (access.isBlank() && (refresh.isBlank() || client.isBlank())) {
            skipped++;
            return;
        }
        entries.add(new Credentials(access, refresh, client, live, source));
    }

    private static String value(JsonElement element, String... path) {
        for (final String key : path) {
            if (!(element instanceof JsonObject object)) return "";
            element = object.get(key);
        }
        if (element instanceof JsonObject wrapped) {
            element = wrapped.get("value");
        }
        return element instanceof JsonPrimitive text && text.isString() ? text.getAsString().strip() : "";
    }

    private static String first(String... values) {
        for (final String value : values) {
            if (!value.isBlank()) return value;
        }
        return "";
    }

    public record Result(List<Credentials> entries, int skipped) {
    }
}
