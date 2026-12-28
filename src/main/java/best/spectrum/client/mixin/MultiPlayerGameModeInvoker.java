/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.prediction.PredictiveAction;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MultiPlayerGameMode.class)
public interface MultiPlayerGameModeInvoker {
    @Accessor("carriedIndex")
    int spectrum$carriedIndex();

    @Accessor("destroyDelay")
    int spectrum$destroyDelay();

    @Accessor("destroyingItem")
    ItemStack spectrum$destroyingItem();

    @Accessor("destroyProgress")
    float spectrum$destroyProgress();

    @Invoker("ensureHasSentCarriedItem")
    void spectrum$ensureHasSentCarriedItem();

    @Invoker("startPrediction")
    void spectrum$startPrediction(ClientLevel level, PredictiveAction action);
}
