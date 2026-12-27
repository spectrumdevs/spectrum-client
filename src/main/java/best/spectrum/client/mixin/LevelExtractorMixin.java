/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.LocalPlayerPoseEvent;
import best.spectrum.client.util.render.RearViewRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
abstract class LevelExtractorMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow protected abstract void extractVisibleEntities(Camera camera, Frustum frustum, DeltaTracker delta,
                                                          LevelRenderState state);
    @Shadow protected abstract void extractVisibleBlockEntities(Camera camera, float partialTick, LevelRenderState state);

    // Both camera transforms must be available before Sodium culls terrain.
    @Inject(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;getCullFrustum()Lnet/minecraft/client/renderer/culling/Frustum;"))
    private void spectrum$prepareRearCamera(DeltaTracker delta, Camera camera, float partialTick, CallbackInfo callback) {
        RearViewRenderer.INSTANCE.prepare(minecraft, camera, delta);
    }

    @ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> spectrum$extractRearView(ObjectArrayList<RenderSection> front,
                                                                  DeltaTracker delta, Camera camera, float partialTick) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        if (!rear.isReady()) return front;

        final LevelRenderer renderer = minecraft.levelRenderer;
        rear.collectSections(renderer);
        renderer.entityRenderDispatcher().prepare(rear.camera(), null);
        renderer.blockEntityRenderDispatcher().prepare(rear.camera().position());
        try {
            extractVisibleEntities(rear.camera(), rear.state().cameraRenderState.cullFrustum, delta, rear.state());
            extractVisibleBlockEntities(rear.camera(), partialTick, rear.state());
        } finally {
            renderer.entityRenderDispatcher().prepare(camera, minecraft.crosshairPickEntity);
            renderer.blockEntityRenderDispatcher().prepare(camera.position());
        }
        return rear.updates(front);
    }

    @ModifyExpressionValue(method = "extractVisibleBlockEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> spectrum$blockEntitySections(ObjectArrayList<RenderSection> front,
                                                                      Camera camera) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        return camera == rear.camera() ? rear.sections() : front;
    }

    @ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState spectrum$localPlayerPose(EntityRenderState state, Camera camera) {
        if (state instanceof AvatarRenderState avatar && camera.isDetached()
                && minecraft.player != null && avatar.id == minecraft.player.getId()) {
            EventManager.getInstance().post(new LocalPlayerPoseEvent(avatar));
        }
        return state;
    }
}
