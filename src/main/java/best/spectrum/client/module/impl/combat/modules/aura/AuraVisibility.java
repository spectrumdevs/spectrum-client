/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

// Keep convex pieces of the target's eye-facing faces, in coordinates relative to the eye.
final class AuraVisibility {
    private final ArrayDeque<Face> remaining = new ArrayDeque<>();
    private Face face;

    AuraVisibility(AABB target) {
        for (final Axis axis : Axis.VALUES) {
            final double near = near(target, axis);
            if (near == 0) continue;

            final Axis side = Axis.VALUES[(axis.ordinal() + 1) % 3];
            final Vec3 min = target.getMinPosition().with(axis, near);
            final Vec3 max = target.getMaxPosition().with(axis, near);
            remaining.add(new Face(axis, List.of(min, min.with(side, max.get(side)), max, max.with(side, min.get(side)))));
        }
    }

    private static double near(AABB box, Axis axis) {
        return Math.clamp(0D, box.min(axis), box.max(axis));
    }

    @Nullable Vec3 next(double reach) {
        face = remaining.pollLast();
        if (face == null) return null;

        Vec3 sum = Vec3.ZERO;
        for (final Vec3 vertex : face.vertices) {
            sum = sum.add(vertex);
        }
        final Vec3 center = sum.scale(1D / face.vertices.size());
        if (center.lengthSqr() <= reach * reach) return center;

        // The closest point is the eye projected onto this face, or a point along its boundary.
        boolean inside = true;
        Vec3 closest = center;
        Vec3 start = face.vertices.getLast();
        for (final Vec3 end : face.vertices) {
            if (start.cross(end).get(face.axis) < 0) {
                inside = false;
            }
            final Vec3 edge = end.subtract(start);
            if (edge.lengthSqr() > 0) {
                final Vec3 point = start.lerp(end, Math.clamp(-start.dot(edge) / edge.lengthSqr(), 0D, 1D));
                if (point.lengthSqr() < closest.lengthSqr()) {
                    closest = point;
                }
            }
            start = end;
        }
        if (inside) {
            closest = Vec3.ZERO.with(face.axis, start.get(face.axis));
        }
        final double margin = reach * reach - closest.lengthSqr();
        if (margin < 0) return center;
        // Stay inside the opening and the reach limit even after the rotation is rounded.
        return closest.lerp(center, 0.5 * margin / (center.lengthSqr() - closest.lengthSqr()));
    }

    void exclude(AABB obstacle) {
        // A point p is hidden if p = t * b for some b in the box and t >= 1. Each near
        // face bounds t from above. Compare it with the lower bounds from the far faces.
        for (final Axis axis : Axis.VALUES) {
            final double near = near(obstacle, axis);
            if (near == 0) continue;
            if (!split(p -> p.get(axis) / near - 1)) return;

            for (final Axis other : Axis.VALUES) {
                if (other == axis) continue;
                final double min = obstacle.min(other);
                final double max = obstacle.max(other);
                if (min <= 0 && !split(p -> p.get(other) - min * (p.get(axis) / near))) return;
                if (max >= 0 && !split(p -> max * (p.get(axis) / near) - p.get(other))) return;
            }
        }
    }

    // Save the part outside this plane for another ray. Only the inside can still be hidden.
    private boolean split(ToDoubleFunction<Vec3> plane) {
        boolean outside = false;
        for (final Vec3 vertex : face.vertices) {
            if (plane.applyAsDouble(vertex) < 0) {
                outside = true;
                break;
            }
        }
        if (!outside) return true;

        final List<Vec3> hidden = new ArrayList<>(face.vertices.size() + 1);
        final List<Vec3> visible = new ArrayList<>(face.vertices.size() + 1);
        Vec3 start = face.vertices.getLast();
        double a = plane.applyAsDouble(start);
        for (final Vec3 end : face.vertices) {
            final double b = plane.applyAsDouble(end);
            if ((a < 0) != (b < 0)) {
                final Vec3 intersection = start.lerp(end, a / (a - b));
                hidden.add(intersection);
                visible.add(intersection);
            }
            (b < 0 ? visible : hidden).add(end);
            start = end;
            a = b;
        }
        if (hidden.isEmpty()) return false;
        remaining.add(new Face(face.axis, visible));
        face = new Face(face.axis, hidden);
        return true;
    }

    private record Face(Axis axis, List<Vec3> vertices) {
    }
}
