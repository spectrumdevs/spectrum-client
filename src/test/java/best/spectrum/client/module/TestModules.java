/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module;

public final class TestModules {
    private TestModules() {
    }

    public static ModuleManager create(ModuleRegistry... registries) {
        return new ModuleManager(registries);
    }
}
