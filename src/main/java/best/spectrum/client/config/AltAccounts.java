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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AltAccounts {
    private static final Gson GSON = new Gson();
    private static final int SCHEMA = 3;
    private static AltAccounts instance;
    private final Path directory;
    private final Path file;
    private final Path bansFile;
    private List<SavedAlt> accounts = List.of();
    private volatile boolean recordHypixelBans;
    private boolean bansUnavailable;

    AltAccounts(Path directory) {
        this.directory = directory;
        file = directory.resolve("accounts.json");
        bansFile = directory.resolve("hypixel-bans.json");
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

    public synchronized boolean canRecordBan(UUID id) {
        // A launcher profile can join before the Accounts screen has loaded the saved preference.
        if (accounts.isEmpty() && Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            try {
                load();
            } catch (IOException ignored) {
                return false;
            }
        }
        return recordHypixelBans && !bansUnavailable
                && accounts.stream().anyMatch(account -> !account.isPending() && account.uuid().equals(id));
    }

    public synchronized void load() throws IOException {
        recordHypixelBans = false;
        bansUnavailable = false;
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
        try {
            accounts = sorted(loadBans(loaded));
        } catch (IOException | IllegalArgumentException | ArithmeticException invalid) {
            // A damaged ban file must not block sign-in or be overwritten.
            accounts = sorted(loaded);
            bansUnavailable = true;
        }
        recordHypixelBans = root.get("recordHypixelBans") instanceof JsonPrimitive flag
                && flag.isBoolean() && flag.getAsBoolean();
    }

    private List<SavedAlt> loadBans(List<SavedAlt> loaded) throws IOException {
        final JsonObject bans = Files.notExists(bansFile, LinkOption.NOFOLLOW_LINKS)
                ? new JsonObject() : JsonFile.read(bansFile);
        final Map<UUID, Long> deadlines = new HashMap<>();
        for (final Map.Entry<String, JsonElement> entry : bans.entrySet()) {
            if (!(entry.getValue() instanceof JsonPrimitive value) || !value.isNumber()) {
                throw new IOException("Invalid ban deadline.");
            }
            final long deadline = value.getAsBigDecimal().longValueExact();
            if (deadline < 0) {
                throw new IOException("Negative ban deadline.");
            }
            deadlines.put(UUID.fromString(entry.getKey()), deadline);
        }

        final List<SavedAlt> result = new ArrayList<>(loaded.size());
        boolean migrate = false;
        for (final SavedAlt account : loaded) {
            final Long deadline = deadlines.get(account.uuid());
            result.add(deadline == null ? account : account.withBan(deadline));
            if (deadline == null && account.hypixelUnbanAt() != null) {
                migrate = true;
            }
        }
        if (migrate) {
            writeBans(result);
        }
        return result;
    }

    private void writeBans(List<SavedAlt> updated) throws IOException {
        final JsonObject bans = new JsonObject();
        for (final SavedAlt account : updated) {
            if (account.hypixelUnbanAt() != null) {
                bans.addProperty(account.uuid().toString(), account.hypixelUnbanAt());
            }
        }
        JsonFile.writeJson(bansFile, bans);
    }

    public synchronized SavedAlt save(SavedAlt previous, SavedAlt account) throws IOException {
        final List<SavedAlt> updated = new ArrayList<>(accounts);
        if (previous != null && !updated.remove(previous)) {
            throw new IOException("Account has changed.");
        }
        if (previous != null) {
            account = previous.updatedFrom(account);
        }
        final SavedAlt saved = merge(updated, account);
        write(updated);
        return saved;
    }

    public synchronized List<SavedAlt> saveAll(List<SavedAlt> batch) throws IOException, InterruptedException {
        if (batch.isEmpty()) return List.of();

        final List<SavedAlt> updated = new ArrayList<>(accounts);
        final List<SavedAlt> saved = new ArrayList<>(batch.size());
        for (final SavedAlt account : batch) {
            saved.add(merge(updated, account));
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        write(updated);
        return saved;
    }

    private static SavedAlt merge(List<SavedAlt> updated, SavedAlt account) {
        for (final SavedAlt saved : updated) {
            // Pending names are only hints. Only merge a repeated import of the same login.
            final boolean duplicate = account.isPending()
                    ? saved.isPending() && account.credentials().canRefresh()
                    && saved.credentials().clientId().equals(account.credentials().clientId())
                    && saved.credentials().refreshToken().equals(account.credentials().refreshToken())
                    : saved.uuid().equals(account.uuid());
            if (duplicate) {
                updated.remove(saved);
                account = saved.updatedFrom(account);
                break;
            }
        }
        updated.add(account);
        return account;
    }

    public synchronized void invalidate(SavedAlt account) throws IOException {
        replace(account, account.markInvalid());
    }

    public synchronized void recordBan(UUID id, long deadline) throws IOException {
        if (!recordHypixelBans || bansUnavailable) return;
        for (int i = 0; i < accounts.size(); i++) {
            final SavedAlt saved = accounts.get(i);
            if (!saved.isPending() && saved.uuid().equals(id)) {
                final List<SavedAlt> updated = new ArrayList<>(accounts);
                updated.set(i, saved.withBan(deadline));
                writeBans(updated);
                accounts = List.copyOf(updated);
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

    public synchronized int remove(List<SavedAlt> selected) throws IOException {
        final Map<String, SavedAlt> targets = new HashMap<>();
        for (final SavedAlt account : selected) {
            targets.put(account.id(), account);
        }

        final List<SavedAlt> updated = new ArrayList<>();
        boolean removedBan = false;
        for (final SavedAlt account : accounts) {
            final SavedAlt target = targets.get(account.id());
            if (target == null || !target.uuid().equals(account.uuid()) || target.invalid() && !account.invalid()) {
                updated.add(account);
            } else {
                targets.remove(account.id());
                removedBan |= account.hypixelUnbanAt() != null;
            }
        }

        final int removed = accounts.size() - updated.size();
        if (removed == 0) return 0;
        write(updated);
        if (!bansUnavailable && removedBan) {
            writeBans(updated);
        }
        return removed;
    }

    private void write(List<SavedAlt> updated) throws IOException {
        write(updated, recordHypixelBans);
    }

    private void write(List<SavedAlt> updated, boolean recordBans) throws IOException {
        final List<SavedAlt> ordered = sorted(updated);
        final JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA);
        root.addProperty("recordHypixelBans", recordBans);
        final JsonArray entries = new JsonArray();
        for (final SavedAlt account : ordered) {
            final JsonObject entry = GSON.toJsonTree(account).getAsJsonObject();
            // Drop old inline deadlines on the next account save, after migration succeeded.
            if (!bansUnavailable) {
                entry.remove("hypixelUnbanAt");
            }
            final JsonObject credentials = entry.remove("credentials").getAsJsonObject();
            credentials.remove("usernameHint");
            entry.asMap().putAll(credentials.asMap());
            entries.add(entry);
        }
        root.add("accounts", entries);
        JsonFile.writeJson(file, root);
        accounts = ordered;
        recordHypixelBans = recordBans;
    }

    private static List<SavedAlt> sorted(List<SavedAlt> accounts) {
        return accounts.stream().sorted(Comparator.comparing(SavedAlt::username, String.CASE_INSENSITIVE_ORDER)).toList();
    }
}
