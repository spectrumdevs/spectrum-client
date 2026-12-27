/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import java.io.IOException;
import java.nio.file.Path;

public final class TestAccounts {
    private TestAccounts() {
    }

    public static AltAccounts create(Path directory) throws IOException {
        final AltAccounts accounts = new AltAccounts(directory);
        accounts.load();
        return accounts;
    }
}
