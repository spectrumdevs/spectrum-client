/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.sodium;

import best.spectrum.client.compat.sodium.CombinedFrustum;
import best.spectrum.client.util.render.RearViewRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.caffeinemc.mods.sodium.client.render.viewport.frustum.Frustum;
import net.caffeinemc.mods.sodium.client.render.viewport.frustum.SimpleFrustum;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
abstract class SodiumWorldRendererMixin {
    @Shadow private RenderSectionManager renderSectionManager;
    @Shadow private UniformBufferManager uniformBufferManager;
    @Unique private Matrix4f spectrum$lastRearMatrix;

    @ModifyVariable(method = "setupTerrain", at = @At("HEAD"), argsOnly = true)
    private Viewport spectrum$bothCameras(Viewport viewport, Camera camera) {
        if (renderSectionManager == null) return viewport;
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        if (!rear.isReady()) {
            if (spectrum$lastRearMatrix != null) {
                renderSectionManager.notifyChangedCamera();
                spectrum$lastRearMatrix = null;
            }
            return viewport;
        }

        // Sodium's culling worker tests boxes relative to the main camera, even in third person.
        final CameraRenderState state = rear.state().cameraRenderState;
        final Vec3 pos = camera.position();
        final Matrix4f matrix = new Matrix4f(state.projectionMatrix).mul(state.viewRotationMatrix)
                .translate((float) (pos.x - state.pos.x), (float) (pos.y - state.pos.y), (float) (pos.z - state.pos.z));
        if (!matrix.equals(spectrum$lastRearMatrix)) {
            renderSectionManager.notifyChangedCamera();
            spectrum$lastRearMatrix = matrix;
        }

        final Frustum front = ((ViewportAccessor) (Object) viewport).spectrum$frustum();
        final Frustum back = new SimpleFrustum(new FrustumIntersection(matrix));
        return new Viewport(new CombinedFrustum(front, back), new Vector3d(pos.x, pos.y, pos.z));
    }

    @Inject(method = "prepareChunkRendering", at = @At("HEAD"))
    private void spectrum$refreshTerrainUniforms(CallbackInfo callback) {
        // Sodium otherwise reuses the first camera's terrain uniforms for the entire frame.
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        if (uniformBufferManager != null && rear.isReady() && !rear.isRendering()) {
            uniformBufferManager.prepareFrame();
        }
    }

    @ModifyVariable(method = "drawChunkLayer", at = @At("HEAD"), argsOnly = true)
    private ChunkRenderMatrices spectrum$rearProjection(ChunkRenderMatrices matrices) {
        final RearViewRenderer rear = RearViewRenderer.INSTANCE;
        if (!rear.isRendering()) return matrices;
        return new ChunkRenderMatrices(rear.state().cameraRenderState.projectionMatrix, matrices.modelView());
    }
}
