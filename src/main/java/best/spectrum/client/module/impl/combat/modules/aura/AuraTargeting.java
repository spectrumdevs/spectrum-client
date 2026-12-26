/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.module.impl.combat.modules.AntiBot;
import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.AimPoint;
import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.AutoBlock;
import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.Mode;
import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.Priority;
import best.spectrum.client.module.impl.combat.modules.aura.AuraSettings.Target;
import best.spectrum.client.util.math.FovUtil;
import best.spectrum.client.util.rotation.Rotation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;

final class AuraTargeting {
    private static final int MAX_GAP_RAYS = 24;

    private AuraTargeting() {
    }

    static Selection select(LocalPlayer player, AuraSettings settings, int lastAttackedId, @Nullable Rotation sent) {
        final Vec3 eye = player.getEyePosition();
        final double halfFov = settings.fov.get() * 0.5;
        final Rotation view = new Rotation(player.getYRot(), player.getXRot());
        final double aim = settings.aimRange.get();
        final AttackRange reach = player.getAttackRangeWith(player.getMainHandItem());
        final double maxReach = reach.effectiveMaxRange(player) + reach.hitboxMargin();
        final double attack = Math.min(settings.attackRange.get(), maxReach);
        final double walls = Math.min(settings.wallReach(), maxReach);
        final double block = settings.autoBlock.get() == AutoBlock.FAKE ? settings.autoBlockRange.get() : -1;
        final double range = Math.max(Math.max(aim, block), walls);
        final Comparator<Rank> order = order(settings.mode.get(), settings.priority.get(),
                settings.hitDelay.get(), lastAttackedId);

        boolean hasBlockTarget = false;
        Entity best = null;
        Rotation rotation = null;
        Rank bestRank = null;
        for (final Entity target : player.level().getEntities(player, player.getBoundingBox().inflate(range + 1D))) {
            final AABB box = pickBox(target);
            final double distance = Math.sqrt(box.distanceToSqr(eye));
            if (distance > range || !eligible(player, target, settings)) continue;

            final Ray ray = new TargetRaycast(player, target, box, eye, range, attack, halfFov)
                    .find(settings.aimPoint.get(), view, sent, walls);
            if (ray == null) continue;
            final boolean inReach = ray.inRange && reach.isInRange(player, ray.hit.getLocation());
            if (target instanceof Fireball && !inReach) continue;

            if (distance <= block) {
                hasBlockTarget = true;
            }
            if (!ray.throughWall && distance > aim) continue;

            final Rank rank = new Rank(target.getId(), inReach, target instanceof Fireball, distance, ray.angle,
                    target instanceof LivingEntity living ? living.getHealth() : 0,
                    target instanceof LivingEntity living ? living.hurtTime : 0);
            if (bestRank == null || order.compare(rank, bestRank) < 0) {
                best = target;
                rotation = ray.rotation;
                bestRank = rank;
            }
        }

        return new Selection(best, rotation, hasBlockTarget);
    }

    static boolean eligible(LocalPlayer player, Entity target, AuraSettings settings) {
        if (target == player || target.level() != player.level() || !target.isAlive() || target.isRemoved()
                || target.isSpectator() || !target.isAttackable() || !target.isPickable()
                || (!settings.targetInvisible.get() && target.isInvisible())) return false;

        final Target type = switch (target) {
            case Player _ -> Target.PLAYERS;
            case Fireball fireball when fireball.is(EntityTypeTags.REDIRECTABLE_PROJECTILE) -> Target.FIREBALLS;
            case NeutralMob _ -> Target.NEUTRAL;
            case Enemy _ -> Target.HOSTILES;
            case Mob _ -> Target.PASSIVE;
            default -> null;
        };
        if (type == null || !settings.targets.get().contains(type)) return false;
        if (AntiBot.isBot(player, target)) return false;
        if (settings.skipShields.get() && target instanceof Player other
                && other.isUsingItem() && other.getUseItem().is(Items.SHIELD)) return false;

        return !AuraTeams.isTeammate(player, target, settings.teams.get());
    }

    private static Comparator<Rank> order(Mode mode, Priority priority, boolean hitDelay, int lastAttackedId) {
        final Comparator<Rank> reach = Comparator.comparing(Rank::inReach).reversed()
                .thenComparing(rank -> !rank.fireball);
        if (mode == Mode.SWITCH) {
            return reach.thenComparing(rank -> rank.id <= lastAttackedId).thenComparingInt(Rank::id);
        }

        return reach.thenComparingDouble(rank -> switch (priority) {
            case DISTANCE -> rank.distance;
            case DISTANCE_REVERSE -> -rank.distance;
            case HEALTH -> rank.health;
            case HEALTH_REVERSE -> -rank.health;
            case HURTTIME -> hitDelay ? rank.distance : rank.hurtTime;
            case FOV -> rank.angle;
        }).thenComparingDouble(Rank::distance).thenComparingInt(Rank::id);
    }

    private static AABB pickBox(Entity entity) {
        return entity.getBoundingBox().inflate(entity.getPickRadius());
    }

    static @Nullable EntityHitResult hit(LocalPlayer player, Entity target, Rotation sent, AuraSettings settings) {
        final double walls = settings.wallReach();
        final double attack = settings.attackRange.get();
        final TargetRaycast cast = new TargetRaycast(player, target, pickBox(target), player.getEyePosition(),
                Math.max(attack, walls), attack, settings.fov.get() * 0.5);
        final Ray ray = cast.trace(sent, walls, null);
        return ray != null && ray.inRange ? ray.hit : null;
    }

    private record Ray(Rotation rotation, EntityHitResult hit, boolean throughWall, boolean inRange, double angle) {
    }

    private record TargetRaycast(LocalPlayer player, Entity target, AABB box, Vec3 eye, double range,
                                 double attack, double halfFov) {
        private @Nullable Ray trace(Rotation rotation, double walls, @Nullable AuraVisibility gaps) {
            // AABB.clip excludes its endpoint. Cast past the limit, then check the actual contact distance.
            final Vec3 delta = Entity.calculateViewVector(rotation.pitch(), rotation.yaw()).scale(range + 1.0E-5);
            final Vec3 end = eye.add(delta);
            final Vec3 point = box.contains(eye) ? eye : box.clip(eye, end).orElse(null);
            if (point == null) return null;
            final double distance = eye.distanceToSqr(point);
            if (distance > range * range) return null;

            final ClipContext context = new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player);
            final BlockHitResult block = player.level().clip(context);
            final boolean throughWall = block.getType() != HitResult.Type.MISS
                    && eye.distanceToSqr(block.getLocation()) <= distance;
            if (throughWall) {
                if (gaps != null) {
                    excludeBlock(gaps, context, block);
                }
                if (walls <= 0 || distance > walls * walls) return null;
            }

            final EntityHitResult first = ProjectileUtil.getEntityHitResult(player, eye, end,
                    player.getBoundingBox().expandTowards(delta).inflate(1D), EntitySelector.CAN_BE_PICKED,
                    eye.distanceToSqr(end));
            if (first == null) return null;
            if (first.getEntity() != target) {
                if (gaps != null && !throughWall) {
                    gaps.exclude(pickBox(first.getEntity()).move(-eye.x, -eye.y, -eye.z));
                }
                return null;
            }
            final double angle = distance == 0 ? 0 : FovUtil.angleBetween(player.getLookAngle(), delta);
            if (angle > halfFov + 1.0E-8) return null;
            return new Ray(rotation, first, throughWall, throughWall || distance <= attack * attack, angle);
        }

        private void excludeBlock(AuraVisibility gaps, ClipContext context, BlockHitResult hit) {
            final BlockPos pos = hit.getBlockPos();
            // The overall shape bounds would close openings in stairs, bars and fences.
            for (final AABB part : context.getBlockShape(player.level().getBlockState(pos), player.level(), pos).toAabbs()) {
                final AABB bounds = part.move(pos);
                if (bounds.distanceToSqr(hit.getLocation()) > 1.0E-12) continue;
                gaps.exclude(bounds.move(-eye.x, -eye.y, -eye.z));
                return;
            }
        }

        private static Rotation towards(Vec3 offset) {
            final Vec2 angles = offset.rotation();
            return new Rotation(angles.y, angles.x);
        }

        private @Nullable Ray find(AimPoint aim, Rotation view, @Nullable Rotation sent, double walls) {
            final Vec3 preferred = aimPoint(box, eye, aim);
            final boolean reachable = box.distanceToSqr(eye) <= attack * attack;
            Ray fallback = trace(box.contains(eye) ? view : towards(preferred.subtract(eye)), walls, null);
            if (fallback != null && (!reachable || fallback.inRange && !fallback.throughWall)) return fallback;

            // Reuse the exact rotation when the player or the last tick already found an opening.
            final Ray crosshair = trace(view, 0, null);
            if (crosshair != null && (!reachable || crosshair.inRange)) return crosshair;
            if (fallback == null) {
                fallback = crosshair;
            }
            if (sent != null && !sent.equals(view)) {
                final Ray previous = trace(sent, 0, null);
                if (previous != null && (!reachable || previous.inRange)) return previous;
            }

            final AuraVisibility gaps = new AuraVisibility(box.move(-eye.x, -eye.y, -eye.z));
            // Bound work per target even for shapes composed of many small boxes.
            for (int i = 0; i < MAX_GAP_RAYS; i++) {
                final Vec3 offset = gaps.next(reachable ? attack : range);
                if (offset == null) break;
                final Ray ray = trace(towards(offset), fallback != null && fallback.inRange ? 0 : walls, gaps);
                if (ray == null) continue;
                if (!reachable || ray.inRange && !ray.throughWall) return ray;
                if (fallback == null || ray.inRange) {
                    fallback = ray;
                }
            }
            return fallback;
        }
    }

    private static Vec3 aimPoint(AABB box, Vec3 eye, AimPoint aim) {
        if (box.contains(eye)) return eye;
        final Vec3 center = box.getCenter();
        return switch (aim) {
            case HEAD -> center.add(0, box.getYsize() * 0.4, 0);
            case TORSO -> center;
            case FEET -> center.add(0, box.getYsize() * -0.4, 0);
            case NEAREST -> {
                final AABB inside = box.deflate(box.getXsize() * 0.025, box.getYsize() * 0.025, box.getZsize() * 0.025);
                yield new Vec3(Math.clamp(eye.x, inside.minX, inside.maxX),
                        Math.clamp(eye.y, inside.minY, inside.maxY),
                        Math.clamp(eye.z, inside.minZ, inside.maxZ));
            }
        };
    }

    private record Rank(int id, boolean inReach, boolean fireball, double distance, double angle,
                        float health, int hurtTime) {
    }

    record Selection(Entity target, Rotation rotation, boolean hasBlockTarget) {
    }
}
