/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.rotation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

public record BlockRaycast(BlockGetter world, Vec3 eye, double reach) {
    private static final Direction[] SIDES = Direction.values();

    public enum Result { FOUND, HIDDEN, SPLIT }

    public record Ray(Vec3 from, Vec3 end, AABB patch) {
        public boolean coveredBy(VoxelShape shape, BlockPos pos) {
            // A single convex box covering all four rays hides this entire patch.
            final Vec3 min = patch.getMinPosition();
            final Vec3 max = patch.getMaxPosition();
            final Direction.Axis across = min.x == max.x ? Direction.Axis.Y : Direction.Axis.X;
            final Vec3 left = min.with(across, max.get(across));
            final Vec3 right = max.with(across, min.get(across));
            for (final AABB part : shape.toAabbs()) {
                final AABB box = part.move(pos);
                if (box.contains(from)) return true;
                if (box.clip(from, min).isPresent() && box.clip(from, max).isPresent()
                        && box.clip(from, left).isPresent() && box.clip(from, right).isPresent()) return true;
            }
            return false;
        }
    }

    public @Nullable BlockHitResult find(BlockPos target) {
        final Pick pick = new Pick(target, null);
        scan(target, pick);
        return pick.hit;
    }

    public void scan(BlockPos target, Function<Ray, Result> probe) {
        final List<AABB> parts = world.getBlockState(target).getShape(world, target).toAabbs();
        for (final Direction face : SIDES) {
            for (final AABB part : parts) {
                final AABB patch = surface(part.move(target), face);
                if (faces(patch, face, eye) && new FaceSearch(eye, probe).find(patch, patch.getCenter())) return;
            }
        }
    }

    public @Nullable BlockHitResult face(BlockPos anchor, BlockState state, Direction face,
                                         boolean raycast, @Nullable Vec3 nextEye) {
        BlockHitResult best = null;
        for (final AABB part : state.getShape(world, anchor).toAabbs()) {
            final AABB patch = surface(part.move(anchor), face);
            if (patch.distanceToSqr(eye) >= reach * reach) continue;

            final BlockHitResult hit;
            if (!raycast) {
                hit = new BlockHitResult(aim(patch, eye, reach), face, anchor, false);
            } else {
                // Clutch may start turning as the next movement exposes a previously hidden face.
                final Vec3 from = faces(patch, face, eye) ? eye : nextEye;
                if (from == null || !faces(patch, face, from)) continue;
                final Pick pick = new Pick(anchor, face);
                if (!new FaceSearch(from, pick).find(patch, patch.getCenter())) continue;
                hit = pick.hit;
            }
            if (best == null || eye.distanceToSqr(hit.getLocation()) < eye.distanceToSqr(best.getLocation())) {
                best = hit;
            }
        }
        return best;
    }

    private static AABB surface(AABB bounds, Direction face) {
        final Direction.Axis axis = face.getAxis();
        final double edge = face.getAxisDirection() == Direction.AxisDirection.POSITIVE
                ? bounds.max(axis) : bounds.min(axis);
        return new AABB(bounds.getMinPosition().with(axis, edge), bounds.getMaxPosition().with(axis, edge));
    }

    private static boolean faces(AABB surface, Direction face, Vec3 from) {
        final Direction.Axis axis = face.getAxis();
        return (from.get(axis) - surface.min(axis)) * face.getAxisDirection().getStep() > 0;
    }

    private final class Pick implements Function<Ray, Result> {
        private final BlockPos target;
        private final @Nullable Direction face;
        private @Nullable BlockHitResult hit;

        private Pick(BlockPos target, @Nullable Direction face) {
            this.target = target;
            this.face = face;
        }

        @Override
        public Result apply(Ray ray) {
            final BlockHitResult first = world.clip(new ClipContext(ray.from(), ray.end(), ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (first.getType() != HitResult.Type.BLOCK) return Result.SPLIT;
            final BlockPos pos = first.getBlockPos();
            if (!first.isInside() && target.equals(pos) && (face == null || face == first.getDirection())
                    && eye.closerThan(first.getLocation(), reach)) {
                hit = first;
                return Result.FOUND;
            }
            return ray.coveredBy(world.getBlockState(pos).getShape(world, pos), pos) ? Result.HIDDEN : Result.SPLIT;
        }
    }

    private static Vec3 aim(AABB surface, Vec3 eye, double reach) {
        final Vec3 center = surface.getCenter();
        if (eye.closerThan(center, reach)) return center;

        // A fixed inset can discard the only corner inside the reach sphere.
        final Vec3 nearest = new Vec3(Math.clamp(eye.x, surface.minX, surface.maxX),
                Math.clamp(eye.y, surface.minY, surface.maxY), Math.clamp(eye.z, surface.minZ, surface.maxZ));
        for (double fraction = 0.5; fraction > 1E-7; fraction *= 0.5) {
            final Vec3 point = nearest.lerp(center, fraction);
            if (eye.closerThan(point, reach)) return point.lerp(nearest, 0.25);
        }
        return nearest;
    }

    private final class FaceSearch {
        private final Vec3 from;
        private final Function<Ray, Result> probe;
        // Bound the work on multipart shapes where several boxes together hide the whole face.
        private int remainingRays = 96;

        private FaceSearch(Vec3 from, Function<Ray, Result> probe) {
            this.from = from;
            this.probe = probe;
        }

        private boolean find(AABB patch, Vec3 preferred) {
            if (remainingRays == 0 || patch.distanceToSqr(eye) >= reach * reach) return false;
            remainingRays--;
            // Check the direction Minecraft will actually use, including its angular rounding.
            final Vec3 point = aim(patch, eye, reach);
            final Vec2 angles = point.subtract(from).rotation();
            final Vec3 end = from.add(Entity.calculateViewVector(angles.x, angles.y).scale(reach));
            final Result result = probe.apply(new Ray(from, end, patch));
            if (result != Result.SPLIT || patch.getSize() < 1E-5) return result == Result.FOUND;

            final Vec3 min = patch.getMinPosition();
            final Vec3 max = patch.getMaxPosition();
            final Direction.Axis across = min.x == max.x ? Direction.Axis.Y : Direction.Axis.X;
            final Vec3 center = patch.getCenter();
            final Vec3[] corners = {min, max, min.with(across, max.get(across)), max.with(across, min.get(across))};
            Arrays.sort(corners, Comparator.comparingDouble(preferred::distanceToSqr));
            for (final Vec3 corner : corners) {
                if (find(new AABB(center, corner), preferred)) return true;
            }
            return false;
        }
    }
}
