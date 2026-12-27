/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.alt.AltManager;
import best.spectrum.client.alt.Credentials;
import best.spectrum.client.alt.HypixelBan;
import best.spectrum.client.alt.MinecraftAuth;
import best.spectrum.client.alt.SavedAlt;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AltAccountsTest {
    @TempDir
    Path root;

    @Test
    void recordsLauncherProfileBeforeOpeningAccountsWithoutRewritingCredentials() throws IOException {
        final AltAccounts setup = new AltAccounts(root);
        setup.load();
        final SavedAlt saved = setup.save(null, account("First", "token"));
        setup.setRecordHypixelBans(true);
        final Path credentials = root.resolve("accounts.json");
        final byte[] original = Files.readAllBytes(credentials);

        final AltAccounts accounts = new AltAccounts(root);
        assertTrue(accounts.canRecordBan(saved.uuid()));
        assertFalse(accounts.canRecordBan(UUID.randomUUID()));
        final HypixelBan ban = HypixelBan.parse(
                "You are temporarily banned for 29d 21h 10m 15s from this server!\n\nReason: Test", 100).orElseThrow();
        accounts.recordBan(saved.uuid(), ban.unbanAtEpochSeconds());
        accounts.load();

        assertEquals(2581915L, accounts.accounts().getFirst().hypixelUnbanAt());
        assertArrayEquals(original, Files.readAllBytes(credentials));
        final JsonObject bans = JsonFile.read(root.resolve("hypixel-bans.json"));
        assertEquals(1, bans.size());
        assertEquals(2581915L, bans.get(saved.uuid().toString()).getAsLong());

        accounts.remove(accounts.accounts());
        assertTrue(JsonFile.read(root.resolve("hypixel-bans.json")).isEmpty());
    }

    @Test
    void banRecordingRequiresExplicitOptInAndPreservesHistoryWhenDisabled() throws IOException {
        final AltAccounts accounts = new AltAccounts(root.resolve("altmanager"));
        accounts.load();
        final SavedAlt first = accounts.save(null, account("First", "token"));
        accounts.save(null, account("Second", "other"));

        accounts.recordBan(first.uuid(), 1234);
        assertFalse(accounts.recordsHypixelBans());
        assertFalse(new AltAccounts(root.resolve("altmanager")).canRecordBan(first.uuid()));
        assertNull(accounts.accounts().getFirst().hypixelUnbanAt());
        assertFalse(Files.exists(root.resolve("altmanager/hypixel-bans.json")));

        accounts.setRecordHypixelBans(true);
        accounts.load();
        assertTrue(accounts.recordsHypixelBans());
        accounts.recordBan(first.uuid(), 1234);
        accounts.recordBan(UUID.randomUUID(), 0);
        accounts.setRecordHypixelBans(false);
        accounts.recordBan(first.uuid(), 0);
        accounts.load();

        assertFalse(accounts.recordsHypixelBans());
        assertEquals(2, accounts.accounts().size());
        assertEquals(1234L, accounts.accounts().getFirst().hypixelUnbanAt());
        assertNull(accounts.accounts().getLast().hypixelUnbanAt());
    }

    @Test
    void damagedBanFileDoesNotBlockAccountsOrLeakDeadlinesIntoCredentials() throws IOException {
        final AltAccounts accounts = new AltAccounts(root);
        accounts.load();
        final SavedAlt first = accounts.save(null, account("First", "token"));
        final SavedAlt second = accounts.save(null, account("Second", "other"));
        accounts.setRecordHypixelBans(true);
        final String damaged = "{\"" + first.uuid() + "\":1234,\"" + second.uuid() + "\":-1}";
        final Path bans = Files.writeString(root.resolve("hypixel-bans.json"), damaged);

        accounts.load();
        assertEquals(2, accounts.accounts().size());
        assertFalse(accounts.canRecordBan(first.uuid()));
        accounts.recordBan(first.uuid(), 0);
        accounts.setRecordHypixelBans(false);
        assertEquals(damaged, Files.readString(bans));
        assertFalse(Files.readString(root.resolve("accounts.json")).contains("hypixelUnbanAt"));
    }

    @Test
    void readsOldAccountsAndPreservesRefreshAndBanOnTokenLogin() throws IOException {
        final Path directory = root.resolve("altmanager");
        final AltAccounts accounts = new AltAccounts(directory);
        accounts.load();
        final Path file = directory.resolve("accounts.json");
        Files.writeString(file, """
                {"schemaVersion":3,"accounts":[{"id":"one","username":"First",
                 "uuid":"00000000-0000-0000-0000-000000000001","accessToken":"old",
                 "refreshToken":"rotate","clientId":"oauth","liveAuth":true,"expiresAt":100,
                 "source":"Manual","invalid":true,"invalidReason":"failed","hypixelUnbanAt":0}]}
                """);
        accounts.load();
        assertFalse(accounts.recordsHypixelBans());
        final SavedAlt old = accounts.accounts().getFirst();
        final SavedAlt result = accounts.save(null, new SavedAlt("two", "NewName", old.uuid(),
                Credentials.token("new", "Manual"), 222, false, null));
        accounts.load();

        assertEquals(List.of(result), accounts.accounts());
        assertEquals("one", result.id());
        assertEquals("NewName", result.username());
        assertEquals(0L, result.hypixelUnbanAt());
        assertFalse(Files.readString(file).contains("hypixelUnbanAt"));
        assertEquals(0L, JsonFile.read(directory.resolve("hypixel-bans.json")).get(old.uuid().toString()).getAsLong());
        assertFalse(result.invalid());
        assertEquals(new Credentials("new", "rotate", "oauth", true, "Manual"), result.credentials());
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
            assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(directory));
        }
    }

    @Test
    void pendingImportsPreserveDifferentLoginsWithTheSameNameHint() throws IOException, InterruptedException {
        final AltAccounts accounts = new AltAccounts(root);
        accounts.load();
        final AltManager manager = new AltManager(accounts, new MinecraftAuth());
        final String first = "M." + "a".repeat(120) + ".b.c.d";
        final String second = "M." + "b".repeat(120) + ".b.c.d";
        Files.createDirectory(accounts.imports());
        Files.writeString(accounts.imports().resolve("sample.txt"), "Example:" + first + "\nexample:" + second);

        assertEquals(new AltManager.ImportResult(2, 0, 2, 0), manager.importAccounts());
        accounts.load();
        final List<SavedAlt> saved = accounts.accounts();
        assertEquals(List.of(first, second), saved.stream().map(account -> account.credentials().refreshToken()).toList());
        assertEquals(2, saved.stream().map(SavedAlt::id).distinct().count());

        assertEquals(new AltManager.ImportResult(0, 2, 2, 0), manager.importAccounts());
        accounts.load();
        assertEquals(saved, accounts.accounts());
    }

    @Test
    void removesCurrentAccountAndBanAfterSelectionChanges() throws IOException {
        final AltAccounts accounts = new AltAccounts(root);
        accounts.load();
        final SavedAlt selected = accounts.save(null, account("First", "token"));
        final SavedAlt other = accounts.save(null, account("Second", "other"));
        accounts.invalidate(selected);
        accounts.setRecordHypixelBans(true);
        accounts.recordBan(selected.uuid(), 1234);

        assertEquals(1, accounts.remove(List.of(selected)));
        accounts.load();
        assertEquals(List.of(other), accounts.accounts());
        assertTrue(JsonFile.read(root.resolve("hypixel-bans.json")).isEmpty());
        assertEquals(0, accounts.remove(List.of(selected)));
    }

    @Test
    void deletingInvalidAccountsSkipsAccountsThatHaveRecovered() throws IOException {
        final AltAccounts accounts = new AltAccounts(root);
        accounts.load();
        final SavedAlt recovered = accounts.save(null, account("First", "token").markInvalid());
        accounts.save(null, account("Second", "other").markInvalid());
        final List<SavedAlt> selected = accounts.accounts();
        final SavedAlt valid = accounts.save(recovered, recovered);

        assertEquals(1, accounts.remove(selected));
        accounts.load();
        assertEquals(List.of(valid), accounts.accounts());
    }

    @Test
    void staleResultsCannotResurrectDeletedCredentials() throws IOException {
        final AltAccounts accounts = new AltAccounts(root);
        accounts.load();
        final SavedAlt first = accounts.save(null, account("First", "token"));
        accounts.remove(List.of(first));
        assertThrows(IOException.class, () -> accounts.save(first, first));
        accounts.invalidate(first);
        accounts.load();
        assertTrue(accounts.accounts().isEmpty());
    }

    @Test
    void malformedFileIsLeftUntouched() throws IOException {
        final AltAccounts accounts = new AltAccounts(root);
        final Path path = Files.writeString(root.resolve("accounts.json"), "{\"accounts\":[{}]}");
        assertThrows(IOException.class, accounts::load);
        assertEquals("{\"accounts\":[{}]}", Files.readString(path));
    }

    private static SavedAlt account(String name, String token) {
        return new SavedAlt(name, name, UUID.randomUUID(), Credentials.token(token, "Manual"), 0, false, null);
    }
}
