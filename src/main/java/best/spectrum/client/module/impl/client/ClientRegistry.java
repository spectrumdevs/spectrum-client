/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.client;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.client.modules.ClickGUI;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.impl.client.modules.UI;

public final class ClientRegistry extends ModuleRegistry {
    public ClientRegistry() {
        super(ModuleCategory.CLIENT);

        register(new ClickGUI());
        register(new HUD());
        register(new UI());
    }
}
