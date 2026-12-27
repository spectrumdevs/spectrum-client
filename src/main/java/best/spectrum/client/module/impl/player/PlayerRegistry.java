/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.player.modules.AutoTool;
import best.spectrum.client.module.impl.player.modules.FastPlace;
import best.spectrum.client.module.impl.player.modules.InvMove;
import best.spectrum.client.module.impl.player.modules.NoSlow;
import best.spectrum.client.module.impl.player.modules.Safewalk;
import best.spectrum.client.module.impl.player.modules.Velocity;
import best.spectrum.client.module.impl.player.modules.automlg.AutoMLG;
import best.spectrum.client.module.impl.player.modules.clutch.Clutch;

public final class PlayerRegistry extends ModuleRegistry {
    public PlayerRegistry() {
        super(ModuleCategory.PLAYER);

        register(AutoMLG::new);
        register(AutoTool::new);
        register(Clutch::new);
        register(FastPlace::new);
        register(InvMove::new);
        register(NoSlow::new);
        register(Safewalk::new);
        register(Velocity::new);
    }
}
