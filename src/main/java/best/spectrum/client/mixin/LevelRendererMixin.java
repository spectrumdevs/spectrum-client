/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.WorldRenderEvent;
import best.spectrum.client.util.render.RearViewRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.gizmos.SimpleGizmoCollector;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Shadow @Final private GameRenderer gameRenderer;

    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V"),
            cancellable = true)
    private void spectrum$finishRearView(CallbackInfo callback) {
        // Both views share one round of chunk compilation, uploads and occlusion updates.
        if (RearViewRenderer.INSTANCE.isRendering()) {
            callback.cancel();
        }
    }

    @WrapOperation(method = "finalizeGizmoCollection", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gizmos/SimpleGizmoCollector;drainGizmos()Ljava/util/List;"))
    private List<SimpleGizmoCollector.GizmoInstance> spectrum$keepMainGizmos(SimpleGizmoCollector collector,
            Operation<List<SimpleGizmoCollector.GizmoInstance>> original) {
        return RearViewRenderer.INSTANCE.isRendering() ? List.of() : original.call(collector);
    }

    @ModifyExpressionValue(method = "extractSectionDrawGroups", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> spectrum$terrain(ObjectArrayList<RenderSection> front) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        return rear.isRendering() ? rear.sections() : front;
    }

    @WrapWithCondition(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;repositionCamera(Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"))
    private boolean spectrum$keepMainViewArea(LevelRenderer renderer, CameraRenderState camera) {
        return !RearViewRenderer.INSTANCE.isRendering();
    }

    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;submitFeatures(Lnet/minecraft/client/renderer/state/level/LevelRenderState;Lnet/minecraft/client/renderer/SubmitNodeCollector;Z)V"),
            index = 0)
    private LevelRenderState spectrum$features(LevelRenderState front) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        return rear.isRendering() ? rear.state() : front;
    }

    @Inject(method = "submitFeatures", at = @At("TAIL"))
    private void spectrum$renderWorld(LevelRenderState levelState, SubmitNodeCollector collector, boolean renderBlockOutline, CallbackInfo callback) {
        if (RearViewRenderer.INSTANCE.isRendering()) return;
        EventManager.getInstance().post(new WorldRenderEvent(collector, levelState.cameraRenderState, gameRenderer.useImprovedTransparency()));
    }
}
