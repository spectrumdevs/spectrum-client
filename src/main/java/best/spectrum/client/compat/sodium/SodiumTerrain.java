/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.sodium;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.util.SodiumChunkSection;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

public final class SodiumTerrain {
    private SodiumTerrain() {
    }

    public static ChunkSectionsToRender prepare(CameraRenderState camera) {
        final SodiumWorldRenderer renderer = SodiumWorldRenderer.instance();
        final ChunkRenderMatrices matrices = new ChunkRenderMatrices(camera.projectionMatrix, camera.viewRotationMatrix);
        final Vec3 pos = camera.pos;
        renderer.prepareChunkRendering(matrices, pos.x, pos.y, pos.z);
        return new SodiumChunkSection(renderer, matrices, pos.x, pos.y, pos.z);
    }
}
