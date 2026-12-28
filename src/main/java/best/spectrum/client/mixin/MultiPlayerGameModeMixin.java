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
import best.spectrum.client.module.impl.combat.modules.Criticals;
import best.spectrum.client.module.impl.player.modules.AutoTool;
import best.spectrum.client.module.impl.player.modules.automlg.AutoMLG;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.placement.PlacementManager;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MultiPlayerGameMode.class)
abstract class MultiPlayerGameModeMixin {
    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;ensureHasSentCarriedItem()V"))
    private boolean spectrum$syncHotbar(MultiPlayerGameMode gameMode) {
        if (PlacementManager.getInstance().keepSilentSlot(Minecraft.getInstance())) return false;
        final AutoMLG mlg = ModuleManager.getInstance().active(AutoMLG.class).orElse(null);
        if (mlg != null && mlg.keepSupportSlot(Minecraft.getInstance())) return false;
        if (BreakManager.getInstance().keepSilentSlot(Minecraft.getInstance())) return false;
        final AutoTool autoTool = ModuleManager.getInstance().active(AutoTool.class).orElse(null);
        return autoTool == null || !autoTool.keepTool(Minecraft.getInstance());
    }

    @ModifyExpressionValue(method = "continueDestroyBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;sameDestroyTarget(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean spectrum$continueMining(boolean sameTarget) {
        // An aborted break retains its target. A delayed click still needs vanilla's start action.
        if (!sameTarget || ((MultiPlayerGameMode) (Object) this).isDestroying()) return sameTarget;
        if (BreakManager.getInstance().isMining()) return false;
        final AutoTool tool = ModuleManager.getInstance().active(AutoTool.class).orElse(null);
        return tool == null || !tool.hasTool();
    }

    @WrapOperation(method = "attack", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void spectrum$criticalAttack(ClientPacketListener connection, Packet<?> packet, Operation<Void> original,
                                         @Local(argsOnly = true) Player player, @Local(argsOnly = true) Entity target) {
        final Criticals criticals = ModuleManager.getInstance().active(Criticals.class).orElse(null);
        if (criticals != null && player instanceof LocalPlayer localPlayer
                && criticals.sendAttack(localPlayer, target, packet)) return;

        original.call(connection, packet);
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
