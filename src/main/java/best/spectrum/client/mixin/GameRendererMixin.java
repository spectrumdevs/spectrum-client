/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.FrameStartEvent;
import best.spectrum.client.event.RendererShutdownEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.render.modules.ViewBobbing;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.util.render.GuiCompositor;
import best.spectrum.client.util.render.RearViewRenderer;
import best.spectrum.client.util.render.font.FontRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.server.packs.resources.ResourceManager;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Unique
    private GuiCompositor spectrum$clickGuiCompositor;

    @Inject(method = "extract", at = @At("HEAD"))
    private void spectrum$frameStart(CallbackInfo ci) {
        RearViewRenderer.INSTANCE.beginFrame();
        EventManager.getInstance().post(new FrameStartEvent(minecraft));
    }

    @ModifyReturnValue(method = "mainRenderTarget", at = @At("RETURN"))
    private RenderTarget spectrum$rearTarget(RenderTarget target) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        return rear.isRendering() ? rear.target() : target;
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V"))
    private void spectrum$renderRearView(LevelRenderer renderer, GraphicsResourceAllocator allocator, boolean outline,
                                         CameraRenderState camera, GpuBufferSlice fog, boolean consistentDepth,
                                         Operation<Void> original) {
        // Mods that cache camera matrices or outline textures for the HUD keep the last world pass.
        RearViewRenderer.INSTANCE.render(renderer, minecraft.gameRenderer.gameRenderState(), allocator, fog);
        original.call(renderer, allocator, outline, camera, fog, consistentDepth);
    }

    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;bobView:Z", opcode = Opcodes.GETFIELD))
    private boolean spectrum$worldBobbing(boolean vanillaBobbing) {
        final ViewBobbing viewBobbing = spectrum$viewBobbing();
        return viewBobbing != null ? viewBobbing.worldBobbing() : vanillaBobbing;
    }

    @ModifyExpressionValue(method = "renderItemInHand", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;bobView:Z", opcode = Opcodes.GETFIELD))
    private boolean spectrum$handBobbing(boolean vanillaBobbing) {
        return spectrum$viewBobbing() != null || vanillaBobbing;
    }

    @WrapOperation(method = {"renderLevel", "renderItemInHand"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void spectrum$scaledBobbing(GameRenderer renderer, CameraRenderState state, PoseStack pose,
                                       Operation<Void> original) {
        final ViewBobbing viewBobbing = spectrum$viewBobbing();
        if (viewBobbing == null) {
            original.call(renderer, state, pose);
            return;
        }
        final CameraEntityRenderState entityState = state.entityRenderState;
        final float previousBob = entityState.bob;
        final float previousWalkDistance = entityState.backwardsInterpolatedWalkDistance;
        entityState.bob = viewBobbing.bob(state.cameraEntityPartialTicks);
        entityState.backwardsInterpolatedWalkDistance = viewBobbing.walkDistance(state.cameraEntityPartialTicks);
        try {
            original.call(renderer, state, pose);
        } finally {
            entityState.bob = previousBob;
            entityState.backwardsInterpolatedWalkDistance = previousWalkDistance;
        }
    }

    @Unique
    private ViewBobbing spectrum$viewBobbing() {
        return ModuleManager.getInstance().active(ViewBobbing.class)
                .filter(module -> module.applies(minecraft)).orElse(null);
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/render/GuiRenderer;endFrame()V", shift = At.Shift.AFTER))
    private void spectrum$renderClickGui(CallbackInfo ci) {
        if (!ClickGuiController.isActive()) {
            return;
        }
        GameRenderer gameRenderer = (GameRenderer) (Object) this;
        if (spectrum$clickGuiCompositor == null) {
            spectrum$clickGuiCompositor = new GuiCompositor(gameRenderer);
        }
        spectrum$clickGuiCompositor.render(minecraft, gameRenderer, ClickGuiController.scalePercent(), ClickGuiController::paint);
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void spectrum$reloadClickGui(ResourceManager resources, CallbackInfo ci) {
        if (RenderSystem.isOnRenderThread()) {
            spectrum$closeCompositor();
        } else {
            minecraft.execute(this::spectrum$closeCompositor);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void spectrum$shutdownRenderer(CallbackInfo ci) {
        EventManager.getInstance().post(new RendererShutdownEvent());
        spectrum$closeCompositor();
    }

    @Unique
    private void spectrum$closeCompositor() {
        RearViewRenderer.INSTANCE.close();
        if (spectrum$clickGuiCompositor != null) {
            spectrum$clickGuiCompositor.close();
            spectrum$clickGuiCompositor = null;
        }
        FontRenderer.close();
    }
}
