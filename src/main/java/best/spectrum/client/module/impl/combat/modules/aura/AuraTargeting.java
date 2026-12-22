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
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

final class AuraTargeting {
    private static final double[] SAMPLES = {0.025, 0.5, 0.975};

    private AuraTargeting() {
    }

    static Selection select(LocalPlayer player, AuraSettings settings, int lastAttackedId) {
        final Vec3 eye = player.getEyePosition();
        final Vec3 look = player.getLookAngle();
        final double aim = settings.aimRange.get();
        final double attack = settings.attackRange.get();
        final double block = settings.autoBlock.get() == AutoBlock.FAKE ? settings.autoBlockRange.get() : -1;
        final double range = Math.max(aim, block);
        final AttackRange reach = player.getAttackRangeWith(player.getMainHandItem());
        final Comparator<Rank> order = order(settings.mode.get(), settings.priority.get(),
                settings.hitDelay.get(), lastAttackedId);

        boolean hasBlockTarget = false;
        Entity best = null;
        Vec3 direction = null;
        Rank bestRank = null;
        for (final Entity target : player.level().getEntities(player, player.getBoundingBox().inflate(range))) {
            final AABB box = target.getBoundingBox();
            final double distance = Math.sqrt(box.distanceToSqr(eye));
            if (distance > range || !eligible(player, target, settings)) continue;

            final Vec3 point = visiblePoint(player, target, eye, settings.aimPoint.get());
            if (point == null) continue;
            final Vec3 offset = point.subtract(eye);
            final double angle = offset.lengthSqr() == 0 ? 0 : FovUtil.angleBetween(look, offset);
            if (angle > settings.fov.get() * 0.5) continue;

            final boolean inReach = offset.lengthSqr() <= attack * attack && reach.isInRange(player, point);
            if (target instanceof Fireball && !inReach) continue;

            if (distance <= block) {
                hasBlockTarget = true;
            }
            if (distance > aim) continue;

            final Rank rank = new Rank(target.getId(), inReach, target instanceof Fireball, distance, angle,
                    target instanceof LivingEntity living ? living.getHealth() : 0,
                    target instanceof LivingEntity living ? living.hurtTime : 0);
            if (bestRank == null || order.compare(rank, bestRank) < 0) {
                best = target;
                direction = offset;
                bestRank = rank;
            }
        }

        if (best == null) return new Selection(null, null, hasBlockTarget);
        final Vec2 angles = direction.lengthSqr() == 0 ? player.getRotationVector() : direction.rotation();
        return new Selection(best, new Rotation(angles.y, angles.x), hasBlockTarget);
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

    static EntityHitResult hit(LocalPlayer player, Entity target, Vec3 eye, Vec3 end) {
        final AABB box = target.getBoundingBox();
        if (box.contains(eye)) return new EntityHitResult(target, eye);

        // Validate the actual box even when vanilla expands a projectile's pick radius.
        final Vec3 point = box.clip(eye, end).orElse(null);
        if (point == null || player.level().clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) return null;

        final EntityHitResult first = ProjectileUtil.getEntityHitResult(player, eye, end,
                new AABB(eye, end).inflate(1D), EntitySelector.CAN_BE_PICKED, eye.distanceToSqr(end));
        return first != null && first.getEntity() == target ? new EntityHitResult(target, point) : null;
    }

    private static Vec3 visiblePoint(LocalPlayer player, Entity target, Vec3 eye, AimPoint aim) {
        final AABB box = target.getBoundingBox();
        final Vec3 point = aimPoint(box, eye, aim);
        final EntityHitResult direct = hit(player, target, eye, point);
        if (direct != null) return direct.getLocation();
        if (aim != AimPoint.NEAREST) return null;

        // Only sample other parts of the box when the nearest point is obstructed.
        Vec3 best = null;
        for (final double x : SAMPLES) {
            for (final double y : SAMPLES) {
                for (final double z : SAMPLES) {
                    final Vec3 sample = new Vec3(box.minX + x * box.getXsize(), box.minY + y * box.getYsize(),
                            box.minZ + z * box.getZsize());
                    final EntityHitResult result = hit(player, target, eye, sample);
                    if (result == null) continue;
                    if (best == null || eye.distanceToSqr(result.getLocation()) < eye.distanceToSqr(best)) {
                        best = result.getLocation();
                    }
                }
            }
        }
        if (best == null) return null;

        Vec3 blocked = point;
        for (int step = 0; step < 5; step++) {
            final Vec3 between = blocked.lerp(best, 0.5);
            final EntityHitResult result = hit(player, target, eye, between);
            if (result == null) {
                blocked = between;
            } else {
                best = result.getLocation();
            }
        }
        return best;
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
