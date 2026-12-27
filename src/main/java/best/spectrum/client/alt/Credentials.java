/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import java.util.Objects;

public record Credentials(String accessToken, String refreshToken, String clientId, boolean liveAuth,
                          String source, String usernameHint) {
    // Older Live desktop grants use a different scope and Xbox ticket format.
    static final String LEGACY_CLIENT_ID = "desktop";

    public Credentials {
        accessToken = Objects.requireNonNullElse(accessToken, "").strip();
        refreshToken = Objects.requireNonNullElse(refreshToken, "").strip();
        clientId = Objects.requireNonNullElse(clientId, "").strip();
        // Schema 3 used a source label in place of the Live desktop grant ID.
        if (liveAuth && clientId.equals("localts")) {
            clientId = LEGACY_CLIENT_ID;
        }
        source = Objects.requireNonNullElse(source, "Manual").strip();
        usernameHint = Objects.requireNonNullElse(usernameHint, "").strip();
        if (accessToken.isEmpty() && (refreshToken.isEmpty() || clientId.isEmpty())) {
            throw new IllegalArgumentException("Missing login credentials.");
        }
    }

    public Credentials(String accessToken, String refreshToken, String clientId, boolean liveAuth, String source) {
        this(accessToken, refreshToken, clientId, liveAuth, source, "");
    }

    public static Credentials token(String token, String source) {
        return new Credentials(token, "", "", false, source);
    }

    public static Credentials manualRefresh(String token, String clientId, boolean liveAuth) {
        if (clientId.isBlank()) {
            return new Credentials("", token, LEGACY_CLIENT_ID, true, "Manual");
        }
        return new Credentials("", token, clientId, liveAuth, "Manual");
    }

    public boolean canRefresh() {
        return !refreshToken.isEmpty() && !clientId.isEmpty();
    }

    @Override
    public String toString() {
        return "Credentials[redacted]";
    }
}
