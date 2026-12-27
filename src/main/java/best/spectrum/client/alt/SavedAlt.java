/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SavedAlt(String id, String username, UUID uuid, Credentials credentials, long expiresAt,
                       boolean invalid, Long hypixelUnbanAt) {
    private static final UUID UNKNOWN_UUID = new UUID(0, 0);

    public SavedAlt {
        Objects.requireNonNull(uuid);
        Objects.requireNonNull(credentials);
        if (id.isBlank() || username.isBlank() || expiresAt < 0 || (hypixelUnbanAt != null && hypixelUnbanAt < 0)) {
            throw new IllegalArgumentException("Invalid saved account.");
        }
    }

    static SavedAlt pending(Credentials credentials) {
        return new SavedAlt(UUID.randomUUID().toString(), credentials.usernameHint(), UNKNOWN_UUID,
                credentials, 0, false, null);
    }

    public boolean isPending() {
        return uuid.equals(UNKNOWN_UUID);
    }

    public boolean isExpired() {
        return expiresAt > 0 && expiresAt <= Instant.now().getEpochSecond();
    }

    public SavedAlt withBan(long deadline) {
        return new SavedAlt(id, username, uuid, credentials, expiresAt, invalid, deadline);
    }

    public SavedAlt markInvalid() {
        return new SavedAlt(id, username, uuid, credentials, expiresAt, true, hypixelUnbanAt);
    }

    SavedAlt renamed(String name) {
        return new SavedAlt(id, name, uuid, credentials, expiresAt, false, hypixelUnbanAt);
    }

    public SavedAlt updatedFrom(SavedAlt next) {
        Credentials login = next.credentials;
        if (!next.isPending() && credentials.canRefresh() && !login.canRefresh()) {
            login = new Credentials(login.accessToken(), credentials.refreshToken(),
                    credentials.clientId(), credentials.liveAuth(), login.source());
        }
        return new SavedAlt(id, next.username, next.uuid, login, next.expiresAt, false, hypixelUnbanAt);
    }
}
