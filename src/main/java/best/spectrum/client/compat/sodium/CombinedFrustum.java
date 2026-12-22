/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.sodium;

import net.caffeinemc.mods.sodium.client.render.viewport.frustum.Frustum;
import org.joml.FrustumIntersection;

/** Sodium builds one chunk list for the frame. Retain anything visible to either camera. */
public record CombinedFrustum(Frustum front, Frustum rear) implements Frustum {
    @Override
    public boolean testSection(float x, float y, float z) {
        return front.testSection(x, y, z) || rear.testSection(x, y, z);
    }

    @Override
    public boolean testSectionExpanded(float x, float y, float z, float extend) {
        return front.testSectionExpanded(x, y, z, extend) || rear.testSectionExpanded(x, y, z, extend);
    }

    @Override
    public boolean testAab(float x, float y, float z, float maxX, float maxY, float maxZ) {
        return front.testAab(x, y, z, maxX, maxY, maxZ) || rear.testAab(x, y, z, maxX, maxY, maxZ);
    }

    @Override
    public int intersectAab(float x, float y, float z, float maxX, float maxY, float maxZ) {
        final int first = front.intersectAab(x, y, z, maxX, maxY, maxZ);
        if (first == FrustumIntersection.INSIDE) return first;

        final int second = rear.intersectAab(x, y, z, maxX, maxY, maxZ);
        if (second == FrustumIntersection.INSIDE) return second;
        return first == FrustumIntersection.INTERSECT ? first : second;
    }
}
