/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.alt;

import best.spectrum.client.config.AltAccounts;

import java.io.IOException;
import java.net.URI;
import java.util.function.Consumer;

public final class AltManager {
    private final AltAccounts accounts;
    private final MinecraftAuth auth;

    public AltManager(AltAccounts accounts, MinecraftAuth auth) {
        this.accounts = accounts;
        this.auth = auth;
    }

    public SavedAlt add(Credentials login) throws IOException, InterruptedException {
        return accounts.save(null, auth.authenticate(login, false));
    }

    public SavedAlt browserLogin(String clientId, Consumer<URI> openBrowser) throws IOException, InterruptedException {
        return accounts.save(null, auth.browserLogin(clientId, openBrowser));
    }

    public SavedAlt authenticate(SavedAlt account, boolean refresh) throws IOException, InterruptedException {
        final SavedAlt verified;
        try {
            verified = auth.authenticate(account.credentials(),
                    refresh || (account.isExpired() && account.credentials().canRefresh()));
        } catch (MinecraftAuth.Rejected rejected) {
            accounts.invalidate(account);
            throw rejected;
        }
        if (!account.isPending() && !account.uuid().equals(verified.uuid())) {
            throw new MinecraftAuth.Failure("The token belongs to a different account.");
        }
        return accounts.save(account, verified);
    }

    public SavedAlt rename(SavedAlt account, String name) throws IOException, InterruptedException {
        final SavedAlt verified = authenticate(account, false);
        checkCancelled();
        return accounts.save(verified, auth.rename(verified, name));
    }

    public SavedAlt changeSkin(SavedAlt account, String file, boolean slim) throws IOException, InterruptedException {
        final byte[] png = Skins.read(accounts.skins(), file);
        final SavedAlt verified = authenticate(account, false);
        checkCancelled();
        auth.uploadSkin(verified, png, slim);
        return verified;
    }

    public ImportResult importAccounts() throws IOException, InterruptedException {
        final AltImporter.Result result = AltImporter.scan(accounts.imports());
        int added = 0;
        int pending = 0;
        int skipped = result.skipped();
        for (final Credentials login : result.entries()) {
            checkCancelled();
            final SavedAlt account;
            if (login.usernameHint().isEmpty()) {
                try {
                    account = auth.authenticate(login, false);
                } catch (IOException | RuntimeException failed) {
                    skipped++;
                    continue;
                }
            } else {
                account = SavedAlt.pending(login);
                pending++;
            }
            accounts.save(null, account);
            added++;
        }
        return new ImportResult(added, pending, skipped);
    }

    private static void checkCancelled() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    public record ImportResult(int added, int pending, int skipped) {
    }
}
