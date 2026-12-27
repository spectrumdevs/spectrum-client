/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.render.modules.Animations;
import best.spectrum.client.module.impl.render.modules.Fullbright;
import best.spectrum.client.module.impl.render.modules.Rotations;
import best.spectrum.client.module.impl.render.modules.ViewBobbing;
import best.spectrum.client.module.impl.render.modules.ViewModel;
import best.spectrum.client.module.impl.render.modules.esp.ESP;
import best.spectrum.client.module.impl.render.modules.imageesp.ImageESP;

public final class RenderRegistry extends ModuleRegistry {
    public RenderRegistry() {
        super(ModuleCategory.RENDER);

        register(Animations::new);
        register(ESP::new);
        register(Fullbright::new);
        register(ImageESP::new);
        register(Rotations::new);
        register(ViewBobbing::new);
        register(ViewModel::new);
    }
}
