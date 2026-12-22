/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.misc.modules.disabler.Disabler;

public final class MiscRegistry extends ModuleRegistry {
    public MiscRegistry() {
        super(ModuleCategory.MISC);

        register(Disabler::new);
    }
}
