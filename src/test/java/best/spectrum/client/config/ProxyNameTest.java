/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.proxy.SavedProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProxyNameTest {
    @TempDir
    Path root;

    @Test
    void savesAndCommandsCompareNamesLikeMinecraftChat() throws IOException {
        final ProxyManager manager = new ProxyManager(root.resolve("proxies.json"));
        final SavedProxy original = new SavedProxy("New  York", "localhost:1080", "", "", SavedProxy.Type.HTTP, null);
        final SavedProxy duplicate = new SavedProxy("new york", "localhost:1081", "", "", SavedProxy.Type.HTTP, null);
        manager.save(null, original);

        assertSame(original, manager.find("New York"));
        assertThrows(IllegalArgumentException.class, () -> manager.save(null, duplicate));
        assertSame(original, manager.find("localhost:1080"));
    }

    @Test
    void ambiguousLegacyNamesCannotDeleteTheWrongProfile() throws IOException {
        final Path file = root.resolve("proxies.json");
        Files.writeString(file, """
                {"activeProxyName":"New  York","proxies":[
                    {"name":"New York","address":"localhost:1080","lastKnownType":"HTTP"},
                    {"name":"New  York","address":"localhost:1081","lastKnownType":"HTTP"}]}
                """);
        final ProxyManager manager = new ProxyManager(file);

        assertThrows(IllegalArgumentException.class, () -> manager.remove(manager.find("New York")));
        assertEquals(2, new ProxyManager(file).proxies().size());
        assertSame(manager.proxies().getLast(), manager.active());
        manager.remove(manager.proxies().getFirst());
        assertSame(manager.active(), manager.find("New York"));
    }
}
