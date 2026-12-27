/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.proxy;

import com.google.common.net.HostAndPort;
import com.google.common.net.InetAddresses;
import com.google.common.net.InternetDomainName;
import com.google.gson.annotations.SerializedName;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record SavedProxy(String name, String address, String username, String password, Type lastKnownType,
                         String sessionId) {
    private static final String SESSION = "{session}";
    private static final Pattern ROYAL_SESSION = Pattern.compile("_session-([a-zA-Z0-9]{8})(?=_|$)");

    public enum Type {
        @SerializedName(value = "NONE", alternate = "AUTO")
        AUTO, SOCKS5, HTTP, SOCKS4
    }

    public SavedProxy {
        address = address.trim();
        final HostAndPort endpoint = parse(address);
        name = name == null || name.isBlank() ? address : name.trim();
        username = Objects.requireNonNullElse(username, "");
        password = Objects.requireNonNullElse(password, "");
        Objects.requireNonNull(lastKnownType);
        if (username.isEmpty() && !password.isEmpty()) {
            throw new IllegalArgumentException("Enter a username for this password.");
        }
        if (lastKnownType == Type.SOCKS4 && !password.isEmpty()) {
            throw new IllegalArgumentException("SOCKS4 only supports a user ID.");
        }
        if (lastKnownType == Type.HTTP && username.contains(":")) {
            throw new IllegalArgumentException("HTTP usernames cannot contain a colon.");
        }

        final boolean royal = isRoyal(endpoint.getHost()) && !password.isEmpty();
        if (royal || username.contains(SESSION) || password.contains(SESSION)) {
            if (sessionId == null || sessionId.isEmpty()) {
                final Matcher supplied = ROYAL_SESSION.matcher(password);
                sessionId = royal && supplied.find() ? supplied.group(1) : newSession();
            } else if (!sessionId.matches("[a-zA-Z0-9]{8}")) {
                throw new IllegalArgumentException("Invalid proxy session.");
            }
        } else {
            sessionId = "";
        }
    }

    private static HostAndPort parse(String address) {
        try {
            final HostAndPort endpoint = HostAndPort.fromString(address).requireBracketsForIPv6();
            final String host = endpoint.getHost();
            if (endpoint.hasPort() && endpoint.getPort() > 0
                    && (InetAddresses.isInetAddress(host) || InternetDomainName.isValid(host))) {
                return endpoint;
            }
        } catch (IllegalArgumentException ignored) {
            // The input can contain accidentally pasted credentials.
        }
        throw new IllegalArgumentException("Enter a host and port, e.g. proxy.example:1080.");
    }

    private static boolean isRoyal(String host) {
        final String domain = host.toLowerCase(Locale.ROOT);
        return domain.equals("geo.iproyal.com") || domain.equals("proxy.iproyal.com")
                || domain.endsWith(".proxy.iproyal.com");
    }

    private static String newSession() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    public boolean sticky() {
        return !sessionId.isEmpty();
    }

    public SavedProxy refresh() {
        if (!sticky()) {
            throw new IllegalArgumentException("This proxy has no session to refresh.");
        }
        return new SavedProxy(name, address, username, password, lastKnownType, newSession());
    }

    public SavedProxy withType(Type type) {
        return new SavedProxy(name, address, username, password, type, sessionId);
    }

    HostAndPort endpoint() {
        return HostAndPort.fromString(address);
    }

    String loginUsername() {
        return username.replace(SESSION, sessionId);
    }

    String loginPassword() {
        final String value = password.replace(SESSION, sessionId);
        if (!sticky() || !isRoyal(endpoint().getHost()) || password.isEmpty()) return value;

        // Only the residential gateways interpret these password options.
        return value.replaceAll("_(session-[^_]*|lifetime-[^_]*|forcerandom-1)(?=_|$)", "")
                + "_session-" + sessionId + "_lifetime-7d";
    }

    @Override
    public String toString() {
        return "SavedProxy[redacted]";
    }
}
