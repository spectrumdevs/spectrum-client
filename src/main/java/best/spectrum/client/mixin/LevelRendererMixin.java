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
import com.mojang.renderpearl.api.textures.GpuSampler;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Shadow @Final private GameRenderer gameRenderer;
    @Shadow private GpuSampler chunkLayerSampler;
    @Shadow protected abstract boolean shouldRenderSky();
    @Shadow protected abstract boolean shouldRenderClouds();

    // The main frame has released its feature buffers, and chunk uploads haven't started yet.
    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V"))
    private void spectrum$renderRearView(CallbackInfo callback) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        if (!rear.isReady()) return;
        rear.render((LevelRenderer) (Object) this, gameRenderer, chunkLayerSampler,
                shouldRenderSky(), shouldRenderClouds());
    }

    @ModifyExpressionValue(method = "extractSectionDrawGroups", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> spectrum$terrain(ObjectArrayList<RenderSection> front) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        return rear.isRendering() ? rear.sections() : front;
    }

    @Inject(method = "submitFeatures", at = @At("TAIL"))
    private void spectrum$renderWorld(LevelRenderState levelState, SubmitNodeCollector collector, boolean renderBlockOutline, CallbackInfo callback) {
        EventManager.getInstance().post(new WorldRenderEvent(collector, levelState.cameraRenderState, gameRenderer.useImprovedTransparency()));
    }
}
