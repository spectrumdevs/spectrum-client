/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.proxy.ProxyProbe;
import best.spectrum.client.proxy.ProxyRoute;
import best.spectrum.client.proxy.SavedProxy;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.netty.channel.ChannelHandler;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public final class ProxyManager {
    private static final Gson GSON = new Gson();
    private static ProxyManager instance;
    private final Path file;
    private List<SavedProxy> proxies = List.of();
    private ProxyRoute route;
    private long selection;
    private boolean unavailable;

    ProxyManager(Path file) {
        this.file = file;
        load();
    }

    public static synchronized ProxyManager getInstance() {
        if (instance == null) {
            final Path config = FabricLoader.getInstance().getConfigDir().resolve(SpectrumClient.MOD_ID);
            instance = new ProxyManager(config.resolve("proxies.json"));
        }
        return instance;
    }

    public synchronized void load() {
        try {
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                proxies = List.of();
                route = null;
                unavailable = false;
                return;
            }
            final JsonObject root = JsonFile.read(file);
            final String key = root.has("activeProxyKey") ? root.get("activeProxyKey").getAsString() : "";
            final String name = root.has("activeProxyName") ? root.get("activeProxyName").getAsString() : "";
            final List<SavedProxy> loaded = new ArrayList<>();
            final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            ProxyRoute selected = null;
            boolean saveSessions = false;
            for (final JsonElement element : root.getAsJsonArray("proxies")) {
                final SavedProxy proxy = GSON.fromJson(element, SavedProxy.class);
                if (!names.add(proxy.name())) {
                    throw new IOException("Duplicate proxy name.");
                }
                loaded.add(proxy);
                final JsonElement session = element.getAsJsonObject().get("sessionId");
                if (proxy.sticky() && (session == null || session.isJsonNull() || session.getAsString().isEmpty())) {
                    saveSessions = true;
                }
                // The original client keyed profiles by address. Providers can share a gateway.
                if (name.isEmpty() ? proxy.address().equalsIgnoreCase(key) : proxy.name().equalsIgnoreCase(name)) {
                    if (selected != null || proxy.lastKnownType() == SavedProxy.Type.AUTO) {
                        throw new IOException("Invalid active proxy.");
                    }
                    selected = new ProxyRoute(proxy);
                }
            }
            if (selected == null && (!key.isEmpty() || !name.isEmpty())) {
                throw new IOException("Missing active proxy.");
            }
            unavailable = false;
            if (saveSessions) {
                write(loaded, selected);
            } else {
                proxies = List.copyOf(loaded);
                route = selected;
            }
        } catch (IOException | RuntimeException invalid) {
            // A damaged configuration must never silently expose the player's direct connection.
            unavailable = true;
        }
    }

    public synchronized boolean unavailable() {
        return unavailable;
    }

    public synchronized List<SavedProxy> proxies() {
        return proxies;
    }

    public synchronized SavedProxy find(String lookup) {
        final List<SavedProxy> names = proxies.stream().filter(proxy -> sameName(proxy.name(), lookup)).toList();
        if (names.size() > 1) {
            throw new IllegalArgumentException("Several proxy names match. Rename one in the proxy manager.");
        }
        if (!names.isEmpty()) return names.getFirst();

        final List<SavedProxy> matches = proxies.stream().filter(proxy -> proxy.address().equalsIgnoreCase(lookup)).toList();
        if (matches.isEmpty()) {
            throw new IllegalArgumentException("Unknown proxy.");
        }
        if (matches.size() > 1) {
            throw new IllegalArgumentException("Several proxies share that address. Use the proxy name.");
        }
        return matches.getFirst();
    }

    private static boolean sameName(String first, String second) {
        // Chat collapses whitespace, but existing profiles and their active selection retain the original spelling.
        return StringUtils.normalizeSpace(first).equalsIgnoreCase(StringUtils.normalizeSpace(second));
    }

    public synchronized SavedProxy active() {
        return route == null ? null : route.proxy();
    }

    public synchronized ProxyRoute route() {
        if (unavailable) {
            throw new IllegalStateException("Cannot read proxies.json. Multiplayer connections are blocked.");
        }
        return route;
    }

    public ChannelHandler wrap(ChannelHandler vanilla) {
        final ProxyRoute current = route();
        return current == null ? vanilla : current.wrap(vanilla);
    }

    public void save(SavedProxy previous, SavedProxy proxy) throws IOException {
        replace(previous, proxy, 0);
    }

    public synchronized Selection select(SavedProxy proxy, boolean refresh) {
        // Record the choice before starting the worker, even when reselecting the active proxy.
        final long request = ++selection;
        return () -> {
            if (refresh && (proxy == null || proxy != active())) {
                throw new IllegalArgumentException("Select the active proxy to refresh its IP.");
            }
            if (!refresh && proxy == active()) return;
            replace(proxy, refresh ? proxy.refresh() : proxy, request);
        };
    }

    @FunctionalInterface
    public interface Selection {
        void apply() throws IOException;
    }

    private void replace(SavedProxy previous, SavedProxy proxy, long request) throws IOException {
        final List<SavedProxy> before;
        final int index;
        final boolean activate;
        synchronized (this) {
            if (request != 0 && request != selection) {
                throw new IOException("Proxy selection changed.");
            }
            before = proxies;
            index = previous == null ? before.size() : indexOf(previous);
            activate = request != 0 || (previous != null && previous == active());
        }
        if (previous == null || !previous.name().equals(proxy.name())) {
            for (final SavedProxy other : before) {
                if (other != previous && sameName(other.name(), proxy.name())) {
                    throw new IllegalArgumentException("Choose a different proxy name.");
                }
            }
        }

        ProxyRoute selected = null;
        if (activate) {
            selected = proxy.lastKnownType() == SavedProxy.Type.AUTO
                    ? ProxyProbe.detect(proxy) : new ProxyRoute(proxy);
            proxy = selected.proxy();
        }

        synchronized (this) {
            if (before != proxies || (request != 0 && request != selection) || Thread.currentThread().isInterrupted()) {
                throw new IOException("Proxy selection changed.");
            }
            final List<SavedProxy> updated = new ArrayList<>(before);
            if (previous == null) {
                updated.add(proxy);
            } else {
                updated.set(index, proxy);
            }
            write(updated, activate ? selected : route);
        }
    }

    public synchronized void disable() throws IOException {
        selection++;
        write(new ArrayList<>(proxies), null);
    }

    public synchronized void remove(SavedProxy proxy) throws IOException {
        final List<SavedProxy> updated = new ArrayList<>(proxies);
        updated.remove(indexOf(proxy));
        write(updated, active() == proxy ? null : route);
    }

    private int indexOf(SavedProxy proxy) throws IOException {
        for (int i = 0; i < proxies.size(); i++) {
            if (proxies.get(i) == proxy) return i;
        }
        throw new IOException("Proxy changed.");
    }

    private void write(List<SavedProxy> updated, ProxyRoute selected) throws IOException {
        if (unavailable) {
            throw new IOException("Cannot overwrite proxies.json.");
        }
        final JsonObject root = new JsonObject();
        root.addProperty("activeProxyKey", selected == null ? "" : selected.proxy().address().toLowerCase(Locale.ROOT));
        root.addProperty("activeProxyName", selected == null ? "" : selected.proxy().name());
        root.add("proxies", GSON.toJsonTree(updated));
        JsonFile.writeJson(file, root);
        proxies = List.copyOf(updated);
        route = selected;
    }
}
