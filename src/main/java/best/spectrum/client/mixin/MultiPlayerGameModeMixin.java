/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.AttackEvent;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.UseItemEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.player.modules.AutoTool;
import best.spectrum.client.module.impl.player.modules.automlg.AutoMLG;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @Shadow private boolean isDestroying;

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;ensureHasSentCarriedItem()V"))
    private boolean spectrum$syncHotbar(MultiPlayerGameMode gameMode) {
        final AutoMLG mlg = ModuleManager.getInstance().active(AutoMLG.class).orElse(null);
        if (mlg != null && mlg.keepSupportSlot(Minecraft.getInstance())) return false;
        if (!gameMode.isDestroying()) return true;
        final AutoTool autoTool = ModuleManager.getInstance().active(AutoTool.class).orElse(null);
        return autoTool == null || !autoTool.keepTool(Minecraft.getInstance());
    }

    @WrapMethod(method = "continueDestroyBlock")
    private boolean spectrum$continueMining(BlockPos pos, Direction direction, Operation<Boolean> original) {
        // Between blocks vanilla counts down the delay, then calls startDestroyBlock itself.
        if (!isDestroying) return original.call(pos, direction);
        return spectrum$mine(pos, direction, original);
    }

    @WrapMethod(method = "startDestroyBlock")
    private boolean spectrum$mine(BlockPos pos, Direction direction, Operation<Boolean> original) {
        final AutoTool autoTool = ModuleManager.getInstance().active(AutoTool.class).orElse(null);
        if (autoTool == null) return original.call(pos, direction);
        return autoTool.mine(Minecraft.getInstance(), pos, () -> original.call(pos, direction));
    }

    @WrapMethod(method = "attack")
    private void spectrum$attack(Player player, Entity target, Operation<Void> original) {
        if (!(player instanceof LocalPlayer localPlayer)) {
            original.call(player, target);
            return;
        }

        EventManager events = EventManager.getInstance();
        AttackEvent.Pre event = new AttackEvent.Pre(localPlayer, target);
        events.post(event);
        if (event.isCancelled()) {
            return;
        }

        original.call(player, target);
        events.post(new AttackEvent.Post(localPlayer, target));
    }

    @WrapMethod(method = "useItem")
    private InteractionResult spectrum$useItem(Player player, InteractionHand hand,
                                               Operation<InteractionResult> original) {
        if (!(player instanceof LocalPlayer localPlayer)) {
            return original.call(player, hand);
        }

        EventManager events = EventManager.getInstance();
        UseItemEvent.Pre event = new UseItemEvent.Pre(localPlayer, hand);
        events.post(event);
        if (event.isCancelled()) {
            return InteractionResult.FAIL;
        }

        InteractionResult result = original.call(player, hand);
        events.post(new UseItemEvent.Post(localPlayer, hand, result));
        return result;
    }
}
