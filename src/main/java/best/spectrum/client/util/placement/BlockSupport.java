/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.util.rotation.BlockRaycast;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

import java.util.List;

public record BlockSupport(boolean connected, @Nullable BlockHitResult hit) {
    private static final List<Direction> SIDES = List.of(Direction.values());

    public static BlockSupport find(CollisionGetter world, BlockPos fill, Vec3 eye, double reach,
                                    boolean raycast, @Nullable Vec3 nextEye) {
        return find(world, fill, eye, reach, raycast, nextEye, SIDES);
    }

    public static @Nullable BlockHitResult horizontal(CollisionGetter world, BlockPos fill, Vec3 eye, double reach,
                                                      boolean raycast) {
        return find(world, fill, eye, reach, raycast, null, Direction.Plane.HORIZONTAL).hit();
    }

    private static BlockSupport find(CollisionGetter world, BlockPos fill, Vec3 eye, double reach,
                                     boolean raycast, @Nullable Vec3 nextEye, Iterable<Direction> sides) {
        final BlockRaycast search = new BlockRaycast(world, eye, reach);
        boolean connected = false;
        BlockHitResult best = null;
        for (final Direction side : sides) {
            final BlockPos anchor = fill.relative(side);
            final BlockState state = world.getBlockState(anchor);
            if (!usable(world, anchor, state)) continue;

            connected = true;
            final BlockHitResult hit = search.face(anchor, state, side.getOpposite(), raycast, nextEye);
            if (hit == null) continue;
            if (best == null || eye.distanceToSqr(hit.getLocation()) < eye.distanceToSqr(best.getLocation())) {
                best = hit;
            }
        }
        if (!connected || !world.isUnobstructed(null, Shapes.block().move(fill))) return new BlockSupport(false, null);
        return new BlockSupport(true, best);
    }

    public static @Nullable BlockHitResult raycast(CollisionGetter world, BlockPos anchor, Direction face,
                                                   Vec3 eye, double reach) {
        final BlockState state = world.getBlockState(anchor);
        if (!usable(world, anchor, state)) return null;
        return new BlockRaycast(world, eye, reach).face(anchor, state, face, true, null);
    }

    static boolean usable(CollisionGetter world, BlockPos anchor, BlockState state) {
        return !state.canBeReplaced() && !state.hasBlockEntity() && world.getWorldBorder().isWithinBounds(anchor)
                && (!(world instanceof Level level) || state.getMenuProvider(level, anchor) == null)
                && !state.getCollisionShape(world, anchor).isEmpty();
    }
}
