/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AltImporterTest {
    @TempDir
    Path directory;

    @Test
    void readsPrismAndNestedLauncherTokensAlongsideCopiedSpectrumAccounts() throws IOException {
        Files.writeString(directory.resolve("accounts.json"), """
                {"accounts":[
                  {"ygg":{"token":"a.b.c"},"msa-client-id":"prism","msa":{"extra":{"refresh_token":"one"}}},
                  {"auth":{"mcToken":{"value":"x.y.z"},"refreshToken":"two",
                    "openUri":"https://login.live.com/authorize?prompt=select_account&client_id=my%2Did"}},
                  {"accessToken":"d.e.f","refreshToken":"three","clientId":"saved","liveAuth":true}
                ]}
                """);

        final AltImporter.Result result = AltImporter.scan(directory);

        assertEquals(0, result.skipped());
        assertEquals(List.of(
                new Credentials("a.b.c", "one", "prism", false, "accounts.json"),
                new Credentials("x.y.z", "two", "my-id", true, "accounts.json"),
                new Credentials("d.e.f", "three", "saved", true, "accounts.json")
        ), result.entries());
    }

    @Test
    void recognizesOfficialAndGdLauncherAccountMaps() throws IOException {
        Files.writeString(directory.resolve("official.json"), """
                {"activeAccountLocalId":"id","accounts":{"id":{"accessToken":"hello","refreshToken":"one"}}}
                """);
        Files.writeString(directory.resolve("gd.json"), """
                {"accounts":{"id":{"refreshToken":"two"}}}
                """);

        assertEquals(List.of(
                new Credentials("", "two", "b9336bf8-c6bb-4344-aabe-63d0bfa8db2e", true, "gd.json"),
                new Credentials("hello", "one", "00000000402B5328", true, "official.json")
        ), AltImporter.scan(directory).entries());
    }

    @Test
    void readsTextInSubfoldersAndPreservesOnlyExplicitUsernameHints() throws IOException {
        final String refresh = "M." + "a".repeat(120) + ".b.c.d";
        final Path folder = Files.createDirectory(directory.resolve("nested"));
        Files.writeString(folder.resolve("tokens.TXT"), """
                \uFEFF# Example
                header.payload.signature
                Player_1:%s
                %s
                """.formatted(refresh, refresh));

        final AltImporter.Result result = AltImporter.scan(directory);

        assertEquals(0, result.skipped());
        assertEquals(List.of(
                Credentials.token("header.payload.signature", "tokens.TXT"),
                new Credentials("", refresh, Credentials.LEGACY_CLIENT_ID, true, "tokens.TXT", "Player_1"),
                new Credentials("", refresh, Credentials.LEGACY_CLIENT_ID, true, "tokens.TXT")
        ), result.entries());
    }

    @Test
    void malformedFilesAndEntriesDoNotBlockValidAccounts() throws IOException {
        Files.writeString(directory.resolve("bad.json"), "{");
        Files.writeString(directory.resolve("mixed.json"), """
                {"accounts":[null,{"refreshToken":"missingClient"},{"accessToken":true},{"accessToken":"a.b.c"}]}
                """);
        Files.writeString(directory.resolve("extra.txt"), "\ninvalid\nuser:password\n");
        Files.writeString(directory.resolve("ignored.log"), "not.a.token");

        final AltImporter.Result result = AltImporter.scan(directory);

        assertEquals(6, result.skipped());
        assertEquals(List.of(Credentials.token("a.b.c", "mixed.json")), result.entries());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void ignoresLinksAndRejectsLinkedImportRoot() throws IOException {
        final Path imports = Files.createDirectory(directory.resolve("imports"));
        final Path outside = Files.createDirectory(directory.resolve("outside"));
        final Path token = Files.writeString(outside.resolve("account.txt"), "a.b.c");
        Files.createSymbolicLink(imports.resolve("token.txt"), token);
        final Path linked = Files.createSymbolicLink(imports.resolve("nested"), outside);

        assertTrue(AltImporter.scan(imports).entries().isEmpty());
        assertThrows(IOException.class, () -> AltImporter.scan(linked));
    }
}
