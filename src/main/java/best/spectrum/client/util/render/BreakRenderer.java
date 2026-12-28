/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import best.spectrum.client.event.WorldRenderEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class BreakRenderer {
    private @Nullable BlockPos target;
    private float previous;
    private float current;

    /** Supply the actual break fraction once per tick, including 1 on completion. */
    public void update(BlockPos pos, float progress) {
        previous = pos.equals(target) && progress >= current ? current : 0;
        current = Math.clamp(progress, 0F, 1F);
        target = pos.immutable();
    }

    public void reset() {
        target = null;
        previous = current = 0;
    }

    float progress(float partialTick) {
        return Mth.lerp(Math.clamp(partialTick, 0F, 1F), previous, current);
    }

    public void render(WorldRenderEvent event, int fillColor, int outlineColor) {
        if (target == null || ((fillColor | outlineColor) >>> 24) == 0) return;
        final Renderer3d renderer = new Renderer3d(event);
        final AABB block = new AABB(target);
        final Minecraft client = Minecraft.getInstance();
        final float size = progress(client.gameRenderer.gameRenderState().levelRenderState.worldPartialTicks);
        if (size > 0 && (fillColor >>> 24) != 0) {
            renderer.cuboid(block.deflate((1D - size) / 2), fillColor, true);
        }
        renderer.wireCuboid(block, outlineColor, true);
    }

    /** The first block is the active break and has its own indicator. */
    public static void renderPath(WorldRenderEvent event, List<BlockPos> path, int color) {
        if (path.size() < 2 || (color >>> 24) == 0) return;
        final Renderer3d renderer = new Renderer3d(event);
        Vec3 from = Vec3.atCenterOf(path.getFirst());
        for (int i = 1; i < path.size(); i++) {
            final AABB block = new AABB(path.get(i));
            final Vec3 to = block.getCenter();
            // Inset neighboring frames so shared edges don't obscure the active outline.
            renderer.wireCuboid(block.deflate(1D / 32), color, true);
            renderer.arrow(from, to, 0.18, color, true);
            from = to;
        }
    }
}
