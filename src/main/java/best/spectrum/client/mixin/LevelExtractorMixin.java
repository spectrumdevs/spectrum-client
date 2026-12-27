/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.LocalPlayerPoseEvent;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.render.modules.esp.ESP;
import best.spectrum.client.util.render.RearViewRenderer;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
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
import net.minecraft.world.entity.Entity;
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
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;isEntityVisible(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDDFJ)Z"))
    private boolean spectrum$glowVisibility(boolean visible, Camera camera, Frustum frustum, @Local Entity entity,
                                            @Share("espColor") LocalIntRef color) {
        if (camera != minecraft.gameRenderer.mainCamera()) return visible;
        final ESP esp = ModuleManager.getInstance().active(ESP.class).orElse(null);
        final int outline = esp == null ? EntityRenderState.NO_OUTLINE : esp.glowColor(entity);
        color.set(outline);
        // Occluded entities still need a render state for the outline shader.
        return visible || outline != EntityRenderState.NO_OUTLINE && frustum.isVisible(entity.getBoundingBox());
    }

    @ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private EntityRenderState spectrum$entityRenderState(EntityRenderState state, Camera camera,
                                                        @Share("espColor") LocalIntRef color) {
        if (color.get() != EntityRenderState.NO_OUTLINE) {
            state.outlineColor = color.get();
        }
        if (state instanceof AvatarRenderState avatar && camera.isDetached()
                && minecraft.player != null && avatar.id == minecraft.player.getId()) {
            EventManager.getInstance().post(new LocalPlayerPoseEvent(avatar));
        }
        return state;
    }
}
