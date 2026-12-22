/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.HUD;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;
import java.util.UUID;

@Mixin(BossHealthOverlay.class)
abstract class BossHealthOverlayMixin {
    @Shadow @Final private Map<UUID, LerpingBossEvent> events;

    @WrapMethod(method = "extractRenderState")
    private void spectrum$tileBossBars(GuiGraphicsExtractor graphics, Operation<Void> original) {
        final HUD hud = events.isEmpty() ? null : ModuleManager.getInstance().active(HUD.class).orElse(null);
        final int offset = hud == null ? 0 : hud.bossBarOffset();
        if (offset == 0) {
            original.call(graphics);
            return;
        }

        // Move labels and bars together without changing vanilla's limit on the number of bars.
        graphics.pose().pushMatrix().translate(0, offset);
        try {
            original.call(graphics);
        } finally {
            graphics.pose().popMatrix();
        }
    }
}
