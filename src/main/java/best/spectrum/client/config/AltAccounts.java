/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.alt.SavedAlt;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class AltAccounts {
    private static final Gson GSON = new Gson();
    private static final int SCHEMA = 3;
    private static AltAccounts instance;
    private final Path directory;
    private final Path file;
    private List<SavedAlt> accounts = List.of();
    private volatile boolean recordHypixelBans;

    AltAccounts(Path directory) {
        this.directory = directory;
        file = directory.resolve("accounts.json");
    }

    public static synchronized AltAccounts getInstance() {
        if (instance == null) {
            final Path config = FabricLoader.getInstance().getConfigDir().resolve(SpectrumClient.MOD_ID);
            instance = new AltAccounts(config.resolve("altmanager"));
        }
        return instance;
    }

    public Path imports() {
        return directory.resolve("imports");
    }

    public Path skins() {
        return directory.resolveSibling("skins");
    }

    public synchronized List<SavedAlt> accounts() {
        return accounts;
    }

    public boolean recordsHypixelBans() {
        return recordHypixelBans;
    }

    public synchronized void setRecordHypixelBans(boolean enabled) throws IOException {
        write(accounts, enabled);
    }

    public synchronized void load() throws IOException {
        recordHypixelBans = false;
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(directory);
        }
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            accounts = List.of();
            return;
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid accounts file.");
        }

        final JsonObject root = JsonFile.read(file);
        final List<SavedAlt> loaded = new ArrayList<>();
        try {
            if (root.has("schemaVersion") && root.get("schemaVersion").getAsInt() > SCHEMA) {
                throw new IOException("Newer accounts format.");
            }
            for (final JsonElement element : root.getAsJsonArray("accounts")) {
                final JsonObject entry = element.getAsJsonObject();
                // The original manager stores credentials alongside the profile in schema 3.
                entry.add("credentials", entry.deepCopy());
                loaded.add(GSON.fromJson(entry, SavedAlt.class));
            }
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid accounts file.");
        }
        accounts = sorted(loaded);
        recordHypixelBans = root.get("recordHypixelBans") instanceof JsonPrimitive flag
                && flag.isBoolean() && flag.getAsBoolean();
    }

    public synchronized SavedAlt save(SavedAlt previous, SavedAlt account) throws IOException {
        final List<SavedAlt> updated = new ArrayList<>(accounts);
        if (previous != null && !updated.remove(previous)) {
            throw new IOException("Account has changed.");
        }
        if (previous != null) {
            account = previous.updatedFrom(account);
        }
        for (final SavedAlt saved : updated) {
            final boolean duplicate = account.isPending()
                    ? saved.isPending() && saved.username().equalsIgnoreCase(account.username())
                    : saved.uuid().equals(account.uuid());
            if (duplicate) {
                updated.remove(saved);
                account = saved.updatedFrom(account);
                break;
            }
        }
        updated.add(account);
        write(updated);
        return account;
    }

    public synchronized void invalidate(SavedAlt account) throws IOException {
        replace(account, account.markInvalid());
    }

    public synchronized void recordBan(UUID id, long deadline) throws IOException {
        if (!recordHypixelBans) return;
        for (final SavedAlt saved : accounts) {
            if (!saved.isPending() && saved.uuid().equals(id)) {
                replace(saved, saved.withBan(deadline));
                return;
            }
        }
    }

    private void replace(SavedAlt previous, SavedAlt next) throws IOException {
        final List<SavedAlt> updated = new ArrayList<>(accounts);
        final int index = updated.indexOf(previous);
        if (index < 0) return;
        updated.set(index, next);
        write(updated);
    }

    public synchronized void remove(List<SavedAlt> selected) throws IOException {
        final List<SavedAlt> updated = new ArrayList<>(accounts);
        if (updated.removeAll(selected)) {
            write(updated);
        }
    }

    private void write(List<SavedAlt> updated) throws IOException {
        write(updated, recordHypixelBans);
    }

    private void write(List<SavedAlt> updated, boolean recordBans) throws IOException {
        final JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA);
        root.addProperty("recordHypixelBans", recordBans);
        final JsonArray entries = new JsonArray();
        for (final SavedAlt account : updated) {
            final JsonObject entry = GSON.toJsonTree(account).getAsJsonObject();
            final JsonObject credentials = entry.remove("credentials").getAsJsonObject();
            credentials.remove("usernameHint");
            entry.asMap().putAll(credentials.asMap());
            entries.add(entry);
        }
        root.add("accounts", entries);
        JsonFile.writeJson(file, root);
        accounts = sorted(updated);
        recordHypixelBans = recordBans;
    }

    private static List<SavedAlt> sorted(List<SavedAlt> accounts) {
        return accounts.stream().sorted(Comparator.comparing(SavedAlt::username, String.CASE_INSENSITIVE_ORDER)).toList();
    }
}
