/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.spearkill.modes;

import best.spectrum.client.util.math.MovementPath;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

final class SpearKillPathing {
    static final double MAX_OFFSET = 9D;
    private static final double MAX_DEPARTURE = 13.5D;
    static final double POSITION_STEP = 0.5D;
    private static final double SCORE_EPSILON = 1.0E-5D;
    private static final double ROUTE_MOVE_LIMIT = 4.5D;
    private static final double RETURN_RISE = 0.125D;
    private static final int MAX_RETURN_WAYPOINTS = 48;
    private static final double ROUTE_STEP = 1D;
    private static final double DETOUR_ALLOWANCE = 12D;
    private static final int MAX_SEARCH_NODES = 128;
    private static final int MAX_DETOUR_CANDIDATES = 8;
    private static final int MAX_APPROACH_WAYPOINTS = 10;
    private static final double FLYING_DRAGON_STANDOFF = 8D;

    private SpearKillPathing() {
    }

    static Plan planCharge(LocalPlayer player, Entity target, KineticWeapon weapon, double speed) {
        boolean flyingDragon = target instanceof EnderDragonPart part
                && !part.parentMob.getPhaseManager().getCurrentPhase().isSitting();
        Plan flat = flyingDragon ? null : planFlatCharge(player, target, weapon, speed);
        Vec3 targetOffset = aimPoint(target).subtract(player.getEyePosition());
        Vec3 targetMotion = KineticWeapon.getMotion(targetOwner(target));
        double flatScore = flat == null ? 0D : closingSpeed(Vec3.directionFromRotation(flat.pitch, flat.yaw),
                flat.impact.subtract(flat.departure), targetMotion);
        Plan routed = planRoutedCharge(player, target, weapon, targetOffset, targetMotion, flatScore, flyingDragon, speed);
        if (routed == null && flyingDragon) {
            return planFlatCharge(player, target, weapon, speed);
        }
        return routed == null ? flat : routed;
    }

    private static Plan planRoutedCharge(LocalPlayer player, Entity target, KineticWeapon weapon, Vec3 targetOffset,
                                      Vec3 targetMotion, double bestScore, boolean flyingDragon, double speed) {
        Vec3 start = player.position();
        Vec3 aimFeet = start.add(targetOffset);
        Vec3 horizontal = targetOffset.multiply(1D, 0D, 1D).normalize();
        if (horizontal.lengthSqr() == 0D) {
            horizontal = Vec3.directionFromRotation(0F, player.getYRot());
        }
        List<Vec3> directions = new ArrayList<>(9);
        for (int index = 0; index < 8; index++) {
            directions.add(horizontal.yRot(index * (Mth.PI / 4F)));
        }
        // A pool rim can shorten every level lane to a submerged target.
        if (!player.isInWater() && target.isInWater() && targetOffset.y < 0D) {
            directions.add(targetOffset.normalize());
        }

        AttackRange reach = player.getAttackRangeWith(player.getUseItem());
        float maxReach = reach.effectiveMaxRange(player);
        final float margin = reach.hitboxMargin();
        double maxStep = speed / 20D;
        double standoff = (reach.effectiveMinRange(player) + maxReach) * 0.5D;
        if (flyingDragon) {
            standoff = Math.max(standoff, Math.min(FLYING_DRAGON_STANDOFF, maxReach + maxStep));
        }
        AABB targetBox = targetBox(target).inflate(margin);
        Plan best = null;
        double bestRouteLength = Double.POSITIVE_INFINITY;
        List<StrikeLane> detours = new ArrayList<>(MAX_DETOUR_CANDIDATES + 1);

        for (Vec3 direction : directions) {
            float yaw = direction.horizontalDistanceSqr() < 1.0E-8D
                    ? player.getYRot() : (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
            float pitch = pitchTo(direction);
            Vec3 look = Vec3.directionFromRotation(pitch, yaw);
            for (double distance = standoff; distance <= maxReach + maxStep; distance += POSITION_STEP) {
                Vec3 impact = aimFeet.subtract(direction.scale(distance));
                Vec3 eyes = eyesAt(player, impact);
                for (double step = maxStep; step > 0D; step -= POSITION_STEP) {
                    Vec3 movement = direction.scale(step);
                    double relativeSpeed = closingSpeed(look, movement, targetMotion);
                    // A long setup makes the dragon's current heading a poor basis for ranking lanes.
                    double score = flyingDragon ? step * 20D : relativeSpeed;
                    if (score + SCORE_EPSILON < bestScore || (best == null && score <= bestScore + SCORE_EPSILON)) {
                        break;
                    }
                    if (!canStrike(player, target, eyes, look, movement, relativeSpeed, reach, weapon, 0, Vec3.ZERO)) {
                        continue;
                    }
                    Vec3 departure = impact.subtract(movement);
                    double routeLength = start.distanceTo(departure) + (flyingDragon ? 0D : impact.distanceTo(start));
                    if (best != null && Math.abs(score - bestScore) <= SCORE_EPSILON && routeLength >= bestRouteLength) {
                        continue;
                    }
                    Vec3 departureEyes = eyesAt(player, departure);
                    if (intersectsTarget(target, targetBox, departureEyes, departureEyes.add(look.scale(maxReach)),
                            margin, Vec3.ZERO)
                            || !MovementPath.canMove(player, departure, impact, false)) {
                        continue;
                    }
                    StrikeLane lane = new StrikeLane(departure, impact, yaw, pitch, score, routeLength);
                    List<Vec3> approach = splitLeg(start, departure);
                    final Plan candidate = routedPlan(player, lane, approach);
                    if (candidate == null) {
                        detours.add(lane);
                        detours.sort(StrikeLane.BEST_FIRST);
                        if (detours.size() > MAX_DETOUR_CANDIDATES) {
                            detours.removeLast();
                        }
                        continue;
                    }
                    double actualLength = routeLength(start, approach) + (flyingDragon ? 0D : routeLength(impact, candidate.retreat));
                    if (best == null || score > bestScore + SCORE_EPSILON
                            || (Math.abs(score - bestScore) <= SCORE_EPSILON && actualLength < bestRouteLength)) {
                        best = candidate;
                        bestScore = score;
                        bestRouteLength = actualLength;
                    }
                    break;
                }
            }
        }
        for (StrikeLane lane : detours) {
            if (lane.score() < bestScore - SCORE_EPSILON
                    || (Math.abs(lane.score() - bestScore) <= SCORE_EPSILON && lane.estimate() >= bestRouteLength)) {
                continue;
            }
            List<Vec3> approach = splitLeg(start, lane.departure());
            if (!canFollow(player, start, approach)) {
                approach = findDetour(player, start, lane.departure());
            }
            final Plan candidate = routedPlan(player, lane, approach);
            if (candidate != null) {
                double actualLength = routeLength(start, approach) + (flyingDragon ? 0D : routeLength(lane.impact(), candidate.retreat));
                if (best == null || lane.score() > bestScore + SCORE_EPSILON || actualLength < bestRouteLength) {
                    best = candidate;
                    bestScore = lane.score();
                    bestRouteLength = actualLength;
                }
            }
        }
        return best;
    }

    private static Plan routedPlan(LocalPlayer player, StrikeLane lane, List<Vec3> approach) {
        final Vec3 start = player.position();
        if (approach.isEmpty() || approach.size() > MAX_APPROACH_WAYPOINTS || !canFollow(player, start, approach)) {
            return null;
        }
        double fallDistance = fallDistanceAfter(start, approach, player.fallDistance);
        fallDistance = nextFallDistance(fallDistance, lane.departure(), lane.impact());
        if (lane.impact().y < lane.departure().y && fallDistance > player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE)
                && MovementPath.hasGround(player, lane.impact())) {
            return null;
        }
        List<Vec3> retreat = descentWaypoints(player, lane.impact(), List.of(start), fallDistance);
        if (retreat.isEmpty() || !canFollow(player, lane.impact(), retreat)) {
            final List<Vec3> reversedRoute = new ArrayList<>(approach.reversed());
            reversedRoute.add(start);
            retreat = descentWaypoints(player, lane.impact(), reversedRoute, fallDistance);
            if (retreat.isEmpty() || !canFollow(player, lane.impact(), retreat)) {
                return null;
            }
        }
        return new Plan(start, lane.departure(), lane.impact(), lane.yaw(), lane.pitch(), approach, retreat);
    }

    private static double routeLength(Vec3 from, List<Vec3> waypoints) {
        double length = 0D;
        for (Vec3 waypoint : waypoints) {
            length += from.distanceTo(waypoint);
            from = waypoint;
        }
        return length;
    }

    private record StrikeLane(Vec3 departure, Vec3 impact, float yaw, float pitch, double score, double estimate) {
        private static final Comparator<StrikeLane> BEST_FIRST = Comparator.comparingDouble(StrikeLane::score)
                .reversed().thenComparingDouble(StrikeLane::estimate);
    }

    private static List<Vec3> splitLeg(Vec3 from, Vec3 to) {
        int count = Math.max(1, (int) Math.ceil(from.distanceTo(to) / ROUTE_MOVE_LIMIT));
        List<Vec3> waypoints = new ArrayList<>(count);
        for (int step = 1; step < count; step++) {
            waypoints.add(from.lerp(to, (double) step / count));
        }
        waypoints.add(to);
        return waypoints;
    }

    static List<Vec3> descentWaypoints(LocalPlayer player, Vec3 from, List<Vec3> waypoints, double fallDistance) {
        List<Vec3> result = new ArrayList<>();
        double dropLimit = Math.max(0.25D, player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE) - 0.75D);
        for (Vec3 waypoint : waypoints) {
            for (Vec3 next : splitLeg(from, waypoint)) {
                while (fallDistance + from.y - next.y > dropLimit && next.y < from.y) {
                    if (result.size() + 2 > MAX_RETURN_WAYPOINTS) {
                        return List.of();
                    }
                    double availableDrop = dropLimit - fallDistance;
                    if (availableDrop > RETURN_RISE) {
                        from = from.lerp(next, availableDrop / (from.y - next.y));
                        result.add(from);
                    }
                    // A brief rise breaks up the fall before the next descent.
                    from = from.add(0D, RETURN_RISE, 0D);
                    result.add(from);
                    fallDistance = 0D;
                }
                result.add(next);
                fallDistance = nextFallDistance(fallDistance, from, next);
                from = next;
            }
        }
        return result;
    }

    private static double fallDistanceAfter(Vec3 from, List<Vec3> waypoints, double fallDistance) {
        for (Vec3 waypoint : waypoints) {
            fallDistance = nextFallDistance(fallDistance, from, waypoint);
            from = waypoint;
        }
        return fallDistance;
    }

    static double nextFallDistance(double fallDistance, Vec3 from, Vec3 to) {
        return to.y > from.y ? 0D : fallDistance + from.y - to.y;
    }

    static List<Vec3> findDetour(LocalPlayer player, Vec3 from, Vec3 to) {
        double maxLength = from.distanceTo(to) + DETOUR_ALLOWANCE;
        PriorityQueue<RouteNode> frontier = new PriorityQueue<>(Comparator
                .comparingDouble((RouteNode node) -> node.distance() + node.position().distanceTo(to))
                .thenComparingDouble(node -> node.position().distanceToSqr(to)));
        Map<BlockPos, RouteNode> visited = new HashMap<>();
        RouteNode start = new RouteNode(BlockPos.ZERO, from, 0D, null);
        frontier.add(start);
        visited.put(start.cell(), start);
        for (int expanded = 0; expanded < MAX_SEARCH_NODES && !frontier.isEmpty(); ) {
            RouteNode current = frontier.remove();
            if (visited.get(current.cell()) != current) {
                continue;
            }
            expanded++;
            Vec3 position = current.position();
            if (position.distanceToSqr(to) <= ROUTE_MOVE_LIMIT * ROUTE_MOVE_LIMIT
                    && MovementPath.canMove(player, position, to, false)) {
                List<Vec3> path = new ArrayList<>();
                path.add(to);
                for (RouteNode node = current; node.previous() != null; node = node.previous()) {
                    path.add(node.position());
                }
                return shortenRoute(player, from, path.reversed());
            }
            double nextDistance = current.distance() + ROUTE_STEP;
            for (Direction direction : Direction.values()) {
                BlockPos cell = current.cell().relative(direction);
                RouteNode prior = visited.get(cell);
                if (prior != null && prior.distance() <= nextDistance) {
                    continue;
                }
                Vec3 next = from.add(cell.getX() * ROUTE_STEP, cell.getY() * ROUTE_STEP, cell.getZ() * ROUTE_STEP);
                if (nextDistance + next.distanceTo(to) > maxLength
                        || !MovementPath.canMove(player, position, next, false)) {
                    continue;
                }
                RouteNode candidate = new RouteNode(cell, next, nextDistance, current);
                visited.put(cell, candidate);
                frontier.add(candidate);
            }
        }
        return List.of();
    }

    private static List<Vec3> shortenRoute(LocalPlayer player, Vec3 from, List<Vec3> path) {
        List<Vec3> result = new ArrayList<>();
        for (int first = 0; first < path.size(); ) {
            int farthest = first;
            for (int candidate = first + 1; candidate < path.size(); candidate++) {
                Vec3 waypoint = path.get(candidate);
                if (from.distanceToSqr(waypoint) > ROUTE_MOVE_LIMIT * ROUTE_MOVE_LIMIT
                        || !MovementPath.canMove(player, from, waypoint, false)) {
                    continue;
                }
                farthest = candidate;
            }
            from = path.get(farthest);
            result.add(from);
            first = farthest + 1;
        }
        return result;
    }

    private record RouteNode(BlockPos cell, Vec3 position, double distance, RouteNode previous) {
    }

    static boolean canFollow(LocalPlayer player, Vec3 from, List<Vec3> waypoints) {
        for (final Vec3 waypoint : waypoints) {
            if (!MovementPath.canMove(player, from, waypoint, false)) {
                return false;
            }
            from = waypoint;
        }
        return true;
    }

    private static Plan planFlatCharge(LocalPlayer player, Entity target, KineticWeapon weapon, double speed) {
        Vec3 start = player.position();
        Vec3 startEyes = player.getEyePosition();
        Vec3 aim = aimPoint(target);
        Vec3 targetOffset = aim.subtract(startEyes);
        Vec3 direction = targetOffset.multiply(1D, 0D, 1D).normalize();
        if (direction.lengthSqr() == 0D) {
            return null;
        }

        AttackRange reach = player.getAttackRangeWith(player.getUseItem());
        float maxReach = reach.effectiveMaxRange(player);
        final float hitboxMargin = reach.hitboxMargin();
        double standoff = (reach.effectiveMinRange(player) + maxReach) * 0.5D;
        double desiredOffset = Math.clamp(targetOffset.horizontalDistance() - standoff, -MAX_OFFSET, MAX_OFFSET);
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        Vec3 targetMotion = KineticWeapon.getMotion(targetOwner(target));
        AABB departureTargetBox = targetBox(target).inflate(hitboxMargin);
        double maxStep = speed / 20D;
        Plan best = null;
        double bestClosingSpeed = 0D;

        for (double offset = desiredOffset; offset >= -MAX_OFFSET; offset -= POSITION_STEP) {
            Vec3 impact = start.add(direction.scale(offset));
            Vec3 eyes = eyesAt(player, impact);
            float pitch = pitchTo(aim.subtract(eyes));
            Vec3 look = Vec3.directionFromRotation(pitch, yaw);
            if (!MovementPath.canMove(player, impact, start, player.onGround())) {
                continue;
            }

            double maximumStep = Math.min(maxStep, offset + MAX_DEPARTURE);
            for (double step = maximumStep; step > 0D; step -= POSITION_STEP) {
                Vec3 movement = direction.scale(step);
                double closingSpeed = closingSpeed(look, movement, targetMotion);
                if (closingSpeed <= bestClosingSpeed) {
                    break;
                }
                if (!canStrike(player, target, eyes, look, movement, closingSpeed, reach, weapon, 0, Vec3.ZERO)) {
                    continue;
                }
                Vec3 departure = impact.subtract(movement);
                Vec3 departureEyes = eyesAt(player, departure);
                Vec3 departureRayEnd = departureEyes.add(look.scale(maxReach));
                if (intersectsTarget(target, departureTargetBox, departureEyes, departureRayEnd, hitboxMargin, Vec3.ZERO)
                        || !MovementPath.canMove(player, start, departure, player.onGround())
                        || !MovementPath.canMove(player, departure, impact, player.onGround())) {
                    continue;
                }

                best = new Plan(start, departure, impact, yaw, pitch, List.of(), List.of());
                bestClosingSpeed = closingSpeed;
                break;
            }
        }
        return best;
    }

    static boolean canStrike(LocalPlayer player, Entity target, Vec3 eyes, Vec3 look, Vec3 movement,
                                     double closingSpeed, AttackRange reach, KineticWeapon weapon, int ticksReady, Vec3 prediction) {
        double advance = look.dot(movement);
        if (!weapon.damageConditions().orElseThrow().test(ticksReady, advance * 20D, closingSpeed, 1D)) {
            return false;
        }

        Vec3 from = eyes.add(look.scale(reach.effectiveMinRange(player)));
        Vec3 to = eyes.add(look.scale(reach.effectiveMaxRange(player) + Math.max(0D, advance)));
        final float margin = reach.hitboxMargin();
        AABB hitbox = targetBox(target).move(prediction).inflate(margin);
        if (!intersectsTarget(target, hitbox, from, to, margin, prediction)) {
            return false;
        }

        final BlockHitResult blockHit = player.level().clipIncludingBorder(new ClipContext(eyes, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (blockHit.getType() == HitResult.Type.MISS) {
            return true;
        }
        Vec3 obstruction = blockHit.getLocation();
        return eyes.distanceToSqr(obstruction) >= eyes.distanceToSqr(from)
                && intersectsTarget(target, hitbox, from, obstruction, margin, prediction);
    }

    private static boolean intersectsTarget(Entity target, AABB hitbox, Vec3 from, Vec3 to, float margin, Vec3 prediction) {
        if (intersects(hitbox, from, to)) {
            return true;
        }
        if (target instanceof EnderDragonPart part) {
            for (EnderDragonPart other : part.parentMob.getSubEntities()) {
                if (other != part && intersects(targetBox(other).move(prediction).inflate(margin), from, to)) {
                    return true;
                }
            }
        }
        return false;
    }

    static Entity targetOwner(Entity target) {
        // Vanilla uses the parent dragon for spear damage and relative speed.
        return target instanceof EnderDragonPart part ? part.parentMob : target;
    }

    static Vec3 aimPoint(Entity target) {
        if (target instanceof EnderDragonPart) {
            return targetBox(target).getCenter();
        }
        Vec3 networkOffset = target.getClientPosition().subtract(target.position());
        return target.getEyePosition().lerp(target.getBoundingBox().getCenter(), 0.5D).add(networkOffset);
    }

    private static AABB targetBox(Entity target) {
        return target.getBoundingBox().move(target.getClientPosition().subtract(target.position()));
    }

    static Vec3 eyesAt(LocalPlayer player, Vec3 position) {
        return position.add(0D, player.getEyeHeight(), 0D);
    }

    static float pitchTo(Vec3 offset) {
        return (float) Math.toDegrees(Math.atan2(-offset.y, offset.horizontalDistance()));
    }

    static boolean canSeeTarget(LocalPlayer player, Entity target) {
        return player.hasLineOfSight(target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, aimPoint(target).y);
    }

    private static boolean intersects(AABB box, Vec3 from, Vec3 to) {
        return box.contains(from) || box.clip(from, to).isPresent();
    }

    static double closingSpeed(Vec3 look, Vec3 movement, Vec3 targetMotion) {
        return Math.max(0D, look.dot(movement.scale(20D).subtract(targetMotion)));
    }

    record Plan(Vec3 start, Vec3 departure, Vec3 impact, float yaw, float pitch,
                List<Vec3> approach, List<Vec3> retreat) {
        boolean isRouted() {
            return !approach.isEmpty();
        }
    }
}
