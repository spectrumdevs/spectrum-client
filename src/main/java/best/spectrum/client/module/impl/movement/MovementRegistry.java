/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.movement.modules.Flight;
import best.spectrum.client.module.impl.movement.modules.MountFly;
import best.spectrum.client.module.impl.movement.modules.NoJumpDelay;
import best.spectrum.client.module.impl.movement.modules.Speed;

public final class MovementRegistry extends ModuleRegistry {
    public MovementRegistry() {
        super(ModuleCategory.MOVEMENT);

        register(Flight::new);
        register(MountFly::new);
        register(NoJumpDelay::new);
        register(Speed::new);
    }
}
