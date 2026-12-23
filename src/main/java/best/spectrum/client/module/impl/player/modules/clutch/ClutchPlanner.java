/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.clutch;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

record ClutchPlanner(CollisionGetter world, Vec3 eye, AABB body, double reach, int delay, boolean voidOnly,
                     double minimumDrop, Motion motion) {
    private static final double EPSILON = 1.0E-6;
    private static final int MAX_TICKS = 40;
    private static final Direction[] SIDES = Direction.values();

    record Motion(int takeoffY, Vec3 groundInput, Vec3 airInput, Vec3 nextEye) {
        Vec3 acceleration(boolean grounded, float friction) {
            if (!grounded) return airInput;
            if (friction <= 0.6) return groundInput;
            return groundInput.scale(0.21600002F / (friction * friction * friction));
        }
    }

    private record Route(int length, @Nullable BlockHitResult hit) {
    }

    @Nullable BlockHitResult find(Vec3 velocity, boolean grounded, double gravity, int wait) {
        // Extend the launch surface. Building a step up at the apex shortens the jump and the click window.
        final int highest = Math.min(motion.takeoffY(), Mth.floor(body.minY + EPSILON));
        final int lowest = Math.max(world.getMinY() + 1, Mth.ceil(eye.y - reach));
        if (highest < lowest) return null;

        AABB box = body;
        AABB contact = body;
        Route best = null;
        final boolean walking = motion.groundInput().horizontalDistanceSqr() > 0;
        int supportedTicks = 0;
        for (int tick = 0; tick < MAX_TICKS && box.minY >= lowest - EPSILON; tick++) {
            if (velocity.horizontalDistanceSqr() < 9.0E-6) {
                if (grounded && !walking && hasGround(box, EPSILON)) break;
                velocity = new Vec3(0, velocity.y, 0);
            }
            if (Math.abs(velocity.y) < 0.003) {
                velocity = velocity.with(Direction.Axis.Y, 0);
            }
            final float friction = grounded ? friction(hasGround(box, EPSILON) ? box : contact) : 1;
            velocity = velocity.add(motion.acceleration(grounded, friction));
            final Vec3 moved = collide(box, velocity);
            final AABB next = box.move(moved);
            if (tick >= wait && moved.y < 0) {
                final int top = Math.min(highest, Mth.floor(box.minY + EPSILON));
                final int bottom = Math.max(lowest, Mth.ceil(next.minY - EPSILON));
                for (int surface = top; surface >= bottom; surface--) {
                    final double depth = voidOnly ? box.minY - world.getMinY() : minimumDrop;
                    // A block directly under the proposed catch already provides a landing.
                    if (hasGround(box, Math.max(depth, box.minY - surface + 1))) break;

                    // Vanilla resolves Y before horizontal travel. Check both contact and the slide after it.
                    final int clicks = 1 + (tick - wait) / (delay + 1);
                    final int limit = best == null ? clicks : Math.min(clicks, best.length());
                    final Route candidate = route(box, next, surface - 1, limit);
                    if (candidate == null) continue;
                    if (candidate.length() == 1 && candidate.hit() != null) return candidate.hit();
                    if (best == null || candidate.length() < best.length() || best.hit() == null) {
                        best = candidate;
                    }
                }
            }

            final double drag = friction * 0.91F;
            grounded = velocity.y < 0 && moved.y != velocity.y;
            if (grounded) {
                contact = box.move(0, moved.y, 0);
                // Look past touchdown for a slide off the edge, without extending an entire walking path.
                if (++supportedTicks >= 3 && walking && hasGround(next, EPSILON)) break;
            } else {
                supportedTicks = 0;
            }
            box = next;
            velocity = new Vec3(moved.x == velocity.x ? moved.x * drag : 0,
                    ((moved.y == velocity.y ? moved.y : 0) - gravity) * 0.98F,
                    moved.z == velocity.z ? moved.z * drag : 0);
        }
        return best == null ? null : best.hit();
    }

    private boolean hasGround(AABB box, double depth) {
        final AABB column = new AABB(box.minX + EPSILON, box.minY - depth - EPSILON, box.minZ + EPSILON,
                box.maxX - EPSILON, box.minY, box.maxZ - EPSILON);
        return !world.noBlockCollision(null, column);
    }

    private Vec3 collide(AABB box, Vec3 motion) {
        final Iterable<VoxelShape> shapes = world.getBlockCollisions(null, box.expandTowards(motion));
        Vec3 moved = Vec3.ZERO;
        for (final Direction.Axis axis : Direction.axisStepOrder(motion)) {
            if (motion.get(axis) != 0) {
                moved = moved.with(axis, Shapes.collide(axis, box.move(moved), shapes, motion.get(axis)));
            }
        }
        return moved;
    }

    private float friction(AABB box) {
        final Vec3 feet = box.getBottomCenter();
        final AABB sole = new AABB(box.minX, feet.y - EPSILON, box.minZ, box.maxX, feet.y, box.maxZ);
        double nearest = Double.POSITIVE_INFINITY;
        float friction = 0.6F;
        for (final BlockPos pos : BlockPos.betweenClosed(sole.expandTowards(0, -1, 0))) {
            final double distance = pos.distToCenterSqr(feet);
            if (distance >= nearest) continue;
            final BlockState state = world.getBlockState(pos);
            final VoxelShape shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty() || !shape.bounds().move(pos).intersects(sole)) continue;
            nearest = distance;
            friction = state.getBlock().getFriction();
        }
        return friction;
    }

    private @Nullable Route route(AABB before, AABB after, int y, int clicks) {
        final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        final Set<BlockPos> seen = new HashSet<>();
        for (final BlockPos pos : BlockPos.betweenClosed(Mth.floor(before.minX + EPSILON), y,
                Mth.floor(before.minZ + EPSILON), Mth.floor(before.maxX - EPSILON), y, Mth.floor(before.maxZ - EPSILON))) {
            if (!canStayOn(pos, after)) continue;
            final BlockPos landing = pos.immutable();
            queue.add(landing);
            seen.add(landing);
        }

        // Work back from the landing cells. Only the first block needs a reachable face right now.
        for (int length = 1; length <= clicks && !queue.isEmpty(); length++) {
            Route best = null;
            for (int count = queue.size(); count > 0; count--) {
                final BlockPos fill = queue.removeFirst();
                if (body.intersects(fill) || !world.getBlockState(fill).canBeReplaced()
                        || !world.getWorldBorder().isWithinBounds(fill)) continue;
                final Route candidate = support(fill, length);
                if (candidate != null && (best == null || best.hit() == null
                        || candidate.hit() != null && closer(candidate.hit(), best.hit()))) {
                    best = candidate;
                }
                if (best != null || length == clicks) continue;
                for (final Direction side : Direction.Plane.HORIZONTAL) {
                    final BlockPos neighbor = fill.relative(side);
                    if (seen.add(neighbor)) queue.addLast(neighbor);
                }
            }
            // Wait for the leading face to come into view instead of widening a bridge behind the player.
            if (best != null) return best;
        }
        return null;
    }

    private boolean canStayOn(BlockPos pos, AABB after) {
        if (overlaps(pos, after)) return true;
        if (delay > 0) return false;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            if (overlaps(pos.relative(side), after)) return true;
        }
        return false;
    }

    private static boolean overlaps(BlockPos pos, AABB box) {
        return box.minX + EPSILON < pos.getX() + 1 && box.maxX - EPSILON > pos.getX()
                && box.minZ + EPSILON < pos.getZ() + 1 && box.maxZ - EPSILON > pos.getZ();
    }

    private @Nullable Route support(BlockPos fill, int length) {
        boolean connected = false;
        BlockHitResult best = null;
        for (final Direction side : SIDES) {
            final BlockPos anchor = fill.relative(side);
            final BlockState state = world.getBlockState(anchor);
            if (state.canBeReplaced() || state.hasBlockEntity() || !world.getWorldBorder().isWithinBounds(anchor)
                    || world instanceof Level level && state.getMenuProvider(level, anchor) != null
                    || state.getCollisionShape(world, anchor).isEmpty()) continue;

            connected = true;
            final Direction face = side.getOpposite();
            for (final AABB part : state.getShape(world, anchor).toAabbs()) {
                final AABB bounds = part.move(anchor);
                final Direction.Axis axis = face.getAxis();
                final double edge = face.getAxisDirection() == Direction.AxisDirection.POSITIVE
                        ? bounds.max(axis) : bounds.min(axis);
                final Vec3 center = bounds.getCenter().with(axis, edge);
                final Vec3 point = eye.closerThan(center, reach) ? center : nearestPoint(bounds).with(axis, edge);
                if (!eye.closerThan(point, reach)) continue;
                // Begin turning while crossing the edge. The controller still requires a real ray at click time.
                final Vec3 from = (eye.get(axis) - edge) * face.getAxisDirection().getStep() > 0
                        ? eye : motion.nextEye();
                final BlockHitResult hit = world.clip(new ClipContext(from, point.relative(side, 0.001),
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
                if (hit.getType() != HitResult.Type.BLOCK || hit.isInside() || hit.getDirection() != face
                        || !anchor.equals(hit.getBlockPos())) continue;
                if (best == null || closer(hit, best)) {
                    best = hit;
                }
            }
        }
        if (!connected || !world.isUnobstructed(null, Shapes.block().move(fill))) return null;
        return new Route(length, best);
    }

    private boolean closer(BlockHitResult hit, BlockHitResult other) {
        return eye.distanceToSqr(hit.getLocation()) < eye.distanceToSqr(other.getLocation());
    }

    private Vec3 nearestPoint(AABB bounds) {
        // Keep a small margin so the ray cannot slip onto an adjacent face at maximum reach.
        final AABB inset = bounds.deflate(0.02);
        return new Vec3(Math.clamp(eye.x, inset.minX, inset.maxX), Math.clamp(eye.y, inset.minY, inset.maxY),
                Math.clamp(eye.z, inset.minZ, inset.maxZ));
    }
}
