/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.proxy.SavedProxy;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProxyManagerTest {
    @TempDir
    Path root;

    @Test
    void oldProfilesKeepTheirSessionThroughReconnectsAndRestartsUntilManualRefresh() throws IOException {
        final Path file = root.resolve("proxies.json");
        Files.writeString(file, """
                {"activeProxyKey":"geo.iproyal.com:12321","proxies":[
                    {"name":"Sticky","address":"geo.iproyal.com:12321","username":"user",
                     "password":"pw_country-de","lastKnownType":"HTTP"},
                    {"name":"Unused","address":"localhost:1080","lastKnownType":"NONE"}]}
                """);
        final ProxyManager manager = new ProxyManager(file);
        assertFalse(manager.unavailable());
        final SavedProxy initial = manager.active();
        assertEquals(SavedProxy.Type.AUTO, manager.proxies().getLast().lastKnownType());
        assertEquals(initial, new ProxyManager(file).active());
        manager.disable();
        assertNull(new ProxyManager(file).active());
        manager.activate(initial);
        assertSame(initial, manager.active());
        manager.refresh(initial);
        assertNotEquals(initial.sessionId(), manager.active().sessionId());
        assertEquals(manager.active(), new ProxyManager(file).active());
        assertThrows(IllegalArgumentException.class, () -> manager.refresh(initial));
        if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
        }
    }

    @Test
    void selectionSurvivesEditsAtASharedGatewayAndDeletionDisablesRouting() throws IOException {
        final Path file = root.resolve("proxies.json");
        final ProxyManager manager = new ProxyManager(file);
        final SavedProxy one = new SavedProxy("One", "127.0.0.1:8080", "a", "", SavedProxy.Type.HTTP, null);
        final SavedProxy two = new SavedProxy("Two", one.address(), "b", "", SavedProxy.Type.SOCKS5, null);
        manager.save(null, one);
        manager.save(null, two);
        assertThrows(IllegalArgumentException.class, () -> manager.save(null, one));
        manager.activate(two);
        final ChannelInboundHandlerAdapter vanilla = new ChannelInboundHandlerAdapter();
        assertNotSame(vanilla, manager.wrap(vanilla));
        assertEquals(two, new ProxyManager(file).active());
        final SavedProxy renamed = new SavedProxy("New", two.address(), "b", "", SavedProxy.Type.SOCKS5, null);
        manager.save(two, renamed);
        assertEquals(renamed, new ProxyManager(file).active());
        manager.remove(renamed);
        assertThrows(IOException.class, () -> manager.activate(renamed));
        assertNull(new ProxyManager(file).active());
        assertSame(vanilla, manager.wrap(vanilla));
    }

    @Test
    void unreadableConfigBlocksConnectionsAndCannotBeOverwritten() throws IOException {
        final Path file = root.resolve("proxies.json");
        Files.writeString(file, "broken");
        final ProxyManager manager = new ProxyManager(file);
        assertThrows(IllegalStateException.class, () -> manager.wrap(new ChannelInboundHandlerAdapter()));
        assertThrows(IOException.class, manager::disable);
        assertEquals("broken", Files.readString(file));
        Files.writeString(file, """
                {"proxies":[]}
                """);
        manager.load();
        assertFalse(manager.unavailable());
        assertNull(manager.active());
    }
}
