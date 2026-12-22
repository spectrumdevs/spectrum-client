/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.module.impl.render.modules.Animations;
import best.spectrum.client.module.impl.render.modules.ViewModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class FirstPersonHandsAndItemsRendererMixin {
    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER), cancellable = true)
    private void spectrum$transformHand(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands,
                                        float partialTick, float pitch, InteractionHand hand, float attack,
                                        ItemStack stack, float equip, PoseStack pose, SubmitNodeCollector collector,
                                        int light, CallbackInfo callback) {
        ViewModel.applyActive(pose, hand);
        final Animations animations = Animations.blocking(player.avatarRenderState, hand, stack);
        if (animations == null) return;

        final ItemStackRenderState item = hand == InteractionHand.MAIN_HAND
                ? hands.mainHandRenderState : hands.offHandRenderState;
        try {
            animations.applyBlock(pose, hand.asArm(player.avatarRenderState.mainArm), attack);
            item.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, 0);
        } finally {
            // Canceling skips vanilla's matching pop.
            pose.popPose();
        }
        callback.cancel();
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE", ordinal = 1,
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void spectrum$idleSword(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands,
                                    float partialTick, float pitch, InteractionHand hand, float attack,
                                    ItemStack stack, float equip, PoseStack pose, SubmitNodeCollector collector,
                                    int light, CallbackInfo callback) {
        if (!player.avatarRenderState.isUsingItem) {
            Animations.applyIdleTilt(pose, hand.asArm(player.avatarRenderState.mainArm), stack);
        }
    }
}
