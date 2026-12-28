/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.util.rotation.BlockRaycast;
import best.spectrum.client.util.rotation.BlockRaycast.Ray;
import best.spectrum.client.util.rotation.BlockRaycast.Result;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.ToDoubleFunction;

record BreakPlanner(CollisionGetter world, Vec3 eye, double reach, ToDoubleFunction<BlockPos> cost) {
    private static final Direction[] SIDES = Direction.values();
    private static final Comparator<Step> ORDER = Comparator.comparingDouble(Step::ticks)
            .thenComparingDouble(Step::firstBreakDistanceSqr);

    private record Step(BlockPos pos, double ticks, double firstBreakDistanceSqr, List<BlockPos> path) {
    }

    static List<BlockPos> plan(LocalPlayer player, boolean nuke, BedTeam team, boolean raycast,
                               ToDoubleFunction<BlockPos> cost) {
        final BreakPlanner planner = new BreakPlanner(player.level(), player.getEyePosition(),
                player.blockInteractionRange(), cost);
        return planner.plan(nuke, team, raycast);
    }

    List<BlockPos> plan(boolean nuke, BedTeam team) {
        return plan(nuke, team, false);
    }

    List<BlockPos> plan(boolean nuke, BedTeam team, boolean raycast) {
        final BlockPos origin = BlockPos.containing(eye);
        final PriorityQueue<Step> queue = new PriorityQueue<>(ORDER
                .thenComparingDouble(step -> step.pos().distToCenterSqr(eye))
                .thenComparing(Step::pos));
        final Set<BlockPos> seen = new HashSet<>();
        for (final BlockPos pos : BlockPos.betweenClosed(new AABB(eye, eye).inflate(reach))) {
            final BlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof AbstractBedBlock)) continue;
            final double distance = new AABB(pos).distanceToSqr(eye);
            if (!reachable(pos, distance)) continue;
            final BlockPos bed = pos.immutable();
            // Exclude both halves from path expansion too, even on a route to another bed.
            seen.add(bed);
            if (team.owns(world, bed, state)) continue;
            final double ticks = nuke ? 0 : cost.applyAsDouble(bed);
            if (!Double.isFinite(ticks)) continue;
            queue.add(new Step(bed, ticks, distance, List.of(bed)));
        }
        if (raycast && !queue.isEmpty()) return visiblePath(queue, nuke);

        // Work back to the eye through connected space. A cheaper entrance may be on the far side.
        while (!queue.isEmpty()) {
            final Step step = queue.remove();
            if (nuke || step.pos().equals(origin)) return List.copyOf(step.path());

            for (final Direction side : SIDES) {
                final BlockPos next = step.pos().relative(side);
                // Air preserves the route score. A solid adds its fixed time and becomes the first break,
                // so the first predecessor popped for a cell always gives its best score.
                if (!seen.add(next)) continue;
                final double distance = new AABB(next).distanceToSqr(eye);
                if (!reachable(next, distance)) continue;
                final BlockState state = world.getBlockState(next);
                if (state.isAir() || state.getShape(world, next).isEmpty()) {
                    queue.add(new Step(next, step.ticks(), step.firstBreakDistanceSqr(), step.path()));
                    continue;
                }
                final double ticks = cost.applyAsDouble(next);
                if (!Double.isFinite(ticks)) continue;
                final List<BlockPos> path = new ArrayList<>(step.path().size() + 1);
                path.add(next);
                path.addAll(step.path());
                queue.add(new Step(next, step.ticks() + ticks, distance, path));
            }
        }
        return List.of();
    }

    private List<BlockPos> visiblePath(PriorityQueue<Step> queue, boolean nuke) {
        final BlockRaycast search = new BlockRaycast(world, eye, reach);
        final Sightlines routes = new Sightlines();
        while (!queue.isEmpty()) {
            final Step bed = queue.remove();
            if (nuke) {
                if (search.find(bed.pos()) != null) return bed.path();
                continue;
            }
            if (routes.best != null && routes.best.ticks() < bed.ticks()) break;
            search.scan(bed.pos(), ray -> routes.score(bed, ray));
        }
        return routes.best == null ? List.of() : List.copyOf(routes.best.path());
    }

    private final class Sightlines {
        private final Map<BlockPos, Double> times = new HashMap<>();
        private @Nullable Step best;

        private Result score(Step bed, Ray ray) {
            // Trace through the whole defense once. Each hit hides the next until we break it.
            final List<BlockPos> path = new ArrayList<>();
            final ClipContext context = new ClipContext(eye, ray.end(), ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, CollisionContext.empty());
            final boolean reached = BlockGetter.traverseBlocks(eye, ray.end(), context, (clip, pos) -> {
                final BlockState state = world.getBlockState(pos);
                final VoxelShape shape = clip.getBlockShape(state, world, pos);
                if (shape.isEmpty()) return null;
                final BlockHitResult hit = world.clipWithInteractionOverride(eye, ray.end(), pos, shape, state);
                if (hit == null) return null;
                if (hit.isInside() || !eye.closerThan(hit.getLocation(), reach)) return false;
                path.add(pos.immutable());
                if (bed.pos().equals(pos)) return true;
                return null;
            }, clip -> false);
            if (!reached) return Result.SPLIT;

            double ticks = bed.ticks();
            boolean covered = true;
            for (int i = 0; i < path.size() - 1; i++) {
                final BlockPos pos = path.get(i);
                final BlockState state = world.getBlockState(pos);
                final boolean mandatory = ray.coveredBy(state.getShape(world, pos), pos);
                if (state.getBlock() instanceof AbstractBedBlock || !reachable(pos, new AABB(pos).distanceToSqr(eye))) {
                    return mandatory ? Result.HIDDEN : Result.SPLIT;
                }
                final double time = times.computeIfAbsent(pos, cost::applyAsDouble);
                if (!Double.isFinite(time)) return mandatory ? Result.HIDDEN : Result.SPLIT;
                ticks += time;
                covered &= mandatory;
            }
            final double first = new AABB(path.getFirst()).distanceToSqr(eye);
            final Step route = new Step(bed.pos(), ticks, first, path);
            if (best == null || ORDER.compare(route, best) < 0) {
                best = route;
            }
            // No other point in this patch can save time if every obstacle covers all four corners.
            if (path.size() == 1) return Result.FOUND;
            return covered ? Result.HIDDEN : Result.SPLIT;
        }
    }

    private boolean reachable(BlockPos pos, double distanceSqr) {
        return distanceSqr < reach * reach && world.getWorldBorder().isWithinBounds(pos)
                && !world.isOutsideBuildHeight(pos);
    }
}
