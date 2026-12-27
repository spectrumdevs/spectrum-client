/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

public final class BoxProjection {
    private static final float MINIMUM_FRONT_W = 1.0E-5F;
    private static final int[][] BOX_EDGES = {
            {0, 1}, {2, 3}, {4, 5}, {6, 7},
            {0, 2}, {1, 3}, {4, 6}, {5, 7},
            {0, 4}, {1, 5}, {2, 6}, {3, 7}
    };

    private float minX = Float.POSITIVE_INFINITY;
    private float minY = Float.POSITIVE_INFINITY;
    private float maxX = Float.NEGATIVE_INFINITY;
    private float maxY = Float.NEGATIVE_INFINITY;

    private BoxProjection() {
    }

    public static @Nullable ScreenRectangle project(AABB box, Matrix4fc projection, Vec3 camera, int width, int height) {
        if (width <= 0 || height <= 0 || box.contains(camera)) return null;

        final BoxProjection bounds = new BoxProjection();
        final Vector4f[] corners = new Vector4f[8];
        for (int corner = 0; corner < corners.length; corner++) {
            final double x = (corner & 1) == 0 ? box.minX : box.maxX;
            final double y = (corner & 2) == 0 ? box.minY : box.maxY;
            final double z = (corner & 4) == 0 ? box.minZ : box.maxZ;
            final Vector4f point = new Vector4f((float) (x - camera.x), (float) (y - camera.y),
                    (float) (z - camera.z), 1.0F).mul(projection);
            corners[corner] = point;
            if (point.w >= MINIMUM_FRONT_W) {
                bounds.include(point.x, point.y, point.w);
            }
        }

        // Include intersections with the plane just in front of the camera before dividing by w.
        for (int[] edge : BOX_EDGES) {
            final Vector4f start = corners[edge[0]];
            final Vector4f end = corners[edge[1]];
            if ((start.w >= MINIMUM_FRONT_W) == (end.w >= MINIMUM_FRONT_W)) continue;

            final float progress = (MINIMUM_FRONT_W - start.w) / (end.w - start.w);
            bounds.include(Mth.lerp(progress, start.x, end.x), Mth.lerp(progress, start.y, end.y), MINIMUM_FRONT_W);
        }
        return bounds.rectangle(width, height);
    }

    private void include(float x, float y, float w) {
        final float normalizedX = x / w;
        final float normalizedY = y / w;
        if (!Float.isFinite(normalizedX) || !Float.isFinite(normalizedY)) return;

        minX = Math.min(minX, normalizedX);
        maxX = Math.max(maxX, normalizedX);
        minY = Math.min(minY, normalizedY);
        maxY = Math.max(maxY, normalizedY);
    }

    private @Nullable ScreenRectangle rectangle(int width, int height) {
        final float left = Math.max(minX, -1.0F);
        final float right = Math.min(maxX, 1.0F);
        final float top = Math.min(maxY, 1.0F);
        final float bottom = Math.max(minY, -1.0F);
        if (right <= left || top <= bottom) return null;

        final int x = Math.round((left + 1.0F) * 0.5F * width);
        final int y = Math.round((1.0F - top) * 0.5F * height);
        return new ScreenRectangle(Math.min(x, width - 1), Math.min(y, height - 1),
                Math.max(1, Math.round((right + 1.0F) * 0.5F * width) - x),
                Math.max(1, Math.round((1.0F - bottom) * 0.5F * height) - y));
    }
}
