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
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public record Placement(BlockPos target, Vec3 point, @Nullable Direction face, Item item, int slot, @Nullable Vec3 aimFrom) {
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
        final Vec3 offset = point.subtract(aimFrom == null ? player.getEyePosition() : aimFrom);
        final Vec2 angles = offset.rotation();
        return new Rotation(offset.horizontalDistanceSqr() < 1.0E-8 ? player.getYRot() : angles.y, angles.x);
    }
}
