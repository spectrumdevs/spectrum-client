/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import best.spectrum.client.module.impl.combat.modules.AntiBot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import org.jspecify.annotations.Nullable;

final class BacktrackTargeting {
    static final double WALL_REACH = 3.0;
    private static final float LEGACY_BORDER = 0.1F;

    private BacktrackTargeting() {
    }

    static boolean unavailable(Minecraft minecraft, boolean weaponsOnly, boolean mouseDown) {
        final LocalPlayer self = minecraft.player;
        if (self == null || !self.isAlive() || minecraft.gui.screen() != null
                || !minecraft.isWindowActive() || !minecraft.mouseHandler.isMouseGrabbed()) return true;
        if (mouseDown && !minecraft.options.keyAttack.isDown()) return true;
        if (!weaponsOnly) return false;
        final ItemStack stack = self.getMainHandItem();
        return !stack.is(ItemTags.SWORDS) && !stack.is(ItemTags.AXES);
    }

    static boolean valid(Minecraft minecraft, Player target, boolean teams) {
        final LocalPlayer self = minecraft.player;
        if (target == self || target == self.getVehicle() || !target.isAlive() || target.deathTime > 0
                || minecraft.getPlayerSocialManager().isFriend(target.getUUID())) return false;

        if (teams && sameTeam(self.connection.getPlayerInfo(self.getUUID()),
                self.connection.getPlayerInfo(target.getUUID()))) return false;
        return !AntiBot.isBot(self, target);
    }

    private static boolean sameTeam(@Nullable PlayerInfo self, @Nullable PlayerInfo target) {
        if (self == null || target == null) return false;
        final PlayerTeam own = self.getTeam();
        final PlayerTeam other = target.getTeam();
        if (own == null || other == null) return false;
        final Component prefix = own.getPlayerPrefix();
        if (!prefix.equals(other.getPlayerPrefix())) return false;
        // Modern scoreboards can put the color on the team instead of in its prefix.
        return !prefix.getString().isEmpty() || own.getColor().equals(other.getColor());
    }

    static @Nullable Player nearest(Minecraft minecraft, Vec3 eye, float min, float max, boolean teams) {
        Player best = null;
        double closest = Double.POSITIVE_INFINITY;
        for (final Player player : minecraft.level.players()) {
            if (player == minecraft.player || !player.isAlive()) continue;
            final double distance = Math.sqrt(hitBox(player).distanceToSqr(eye));
            if (distance < closest && inBand(distance, min, max) && valid(minecraft, player, teams)) {
                best = player;
                closest = distance;
            }
        }
        return best;
    }

    static boolean inBand(double distance, float min, float max) {
        return distance >= Math.min(min, max) && distance <= Math.max(min, max);
    }

    static AABB hitBox(Player target) {
        return target.getBoundingBox().inflate(LEGACY_BORDER);
    }

    static AABB boxAt(Player target, Vec3 position) {
        return hitBox(target).move(position.subtract(target.position()));
    }

    static boolean exposed(LocalPlayer self, AABB box, Vec3 eye, boolean requireReach) {
        for (int i = 0; i < 10; i++) {
            final Vec3 point = sample(box, eye, i);
            if (requireReach && eye.distanceToSqr(point) > WALL_REACH * WALL_REACH) continue;
            if (self.level().clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, self)).getType() == HitResult.Type.MISS) return true;
        }
        return false;
    }

    static Vec3 sample(AABB box, Vec3 eye, int index) {
        if (index == 0) {
            return new Vec3(Math.clamp(eye.x, box.minX, box.maxX), Math.clamp(eye.y, box.minY, box.maxY),
                    Math.clamp(eye.z, box.minZ, box.maxZ));
        }
        final Vec3 center = box.getCenter();
        if (index == 1) return center;

        // Inset the eight corners slightly so a ray grazing an edge cannot count as visible.
        final int corner = index - 2;
        return new Vec3((corner & 4) == 0 ? box.minX : box.maxX, (corner & 2) == 0 ? box.minY : box.maxY,
                (corner & 1) == 0 ? box.minZ : box.maxZ).lerp(center, 0.01);
    }
}
