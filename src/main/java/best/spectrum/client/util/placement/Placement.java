/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.util.rotation.Rotation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public record Placement(BlockPos target, Vec3 point, @Nullable Direction face, Item item, int slot, @Nullable Vec3 nextEye) {
    public Placement(BlockPos target, Vec3 point, @Nullable Direction face, Item item, int slot) {
        this(target, point, face, item, slot, null);
    }

    public boolean matches(BlockHitResult hit) {
        if (hit.getType() != HitResult.Type.BLOCK || hit.isWorldBorderHit()) return false;
        if (item == Items.BUCKET) return target.equals(hit.getBlockPos());
        if (hit.isInside()) return false;
        if (target.equals(hit.getBlockPos())) return item instanceof BlockItem;
        return face == hit.getDirection() && target.equals(hit.getBlockPos().relative(face));
    }

    public Rotation rotation(LocalPlayer player) {
        return rotation(player.getEyePosition(), player.getYRot());
    }

    Rotation rotation(Vec3 eye, float yaw) {
        // Look ahead only while crossing a hidden edge. A visible face must line up with the current eye.
        final boolean approaching = face != null && nextEye != null
                && (eye.get(face.getAxis()) - point.get(face.getAxis())) * face.getAxisDirection().getStep() <= 0;
        final Vec3 offset = point.subtract(approaching ? nextEye : eye);
        final Vec2 angles = offset.rotation();
        return new Rotation(offset.horizontalDistanceSqr() < 1.0E-8 ? yaw : angles.y, angles.x);
    }

    float pitchAtYaw(Vec3 eye, float yaw) {
        final Vec3 offset = point.subtract(eye);
        if (face == null || face.getAxis().isVertical()) return offset.rotation().x;

        // The yaw used for movement can intersect a side closer than its center, especially on diagonals.
        final Direction.Axis axis = face.getAxis();
        final Vec3 direction = Entity.calculateViewVector(0, yaw);
        final double distance = offset.get(axis) / direction.get(axis);
        if (distance <= 0 || !Double.isFinite(distance)) return offset.rotation().x;
        return (float) (-Math.atan2(offset.y, distance) * Mth.RAD_TO_DEG);
    }
}
