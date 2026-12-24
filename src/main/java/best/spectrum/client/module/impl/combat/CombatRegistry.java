/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.impl.combat.modules.AntiBot;
import best.spectrum.client.module.impl.combat.modules.Criticals;
import best.spectrum.client.module.impl.combat.modules.KeepSprint;
import best.spectrum.client.module.impl.combat.modules.aura.Aura;
import best.spectrum.client.module.impl.combat.modules.backtrack.Backtrack;
import best.spectrum.client.module.impl.combat.modules.spearkill.SpearKill;

public final class CombatRegistry extends ModuleRegistry {
    public CombatRegistry() {
        super(ModuleCategory.COMBAT);

        register(AntiBot::new);
        register(Aura::new);
        register(Backtrack::new);
        register(Criticals::new);
        register(KeepSprint::new);
        register(SpearKill::new);
    }
}
