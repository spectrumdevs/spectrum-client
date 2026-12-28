/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.BlockSupport;
import best.spectrum.client.util.placement.BuildingBlocks;
import best.spectrum.client.util.placement.Placement;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class BlockInPlanner {
    private final List<BlockPos> openings = new ArrayList<>(9);
    private final Set<BlockPos> placed = new LinkedHashSet<>();
    private @Nullable BlockPos origin;
    private boolean triedRoofSupport;

    @Nullable Placement plan(LocalPlayer player, BlockPos bed, boolean cornerOnly, boolean raycast) {
        final BlockPos feet = player.blockPosition();
        final Level world = player.level();
        if (!feet.equals(origin)) {
            reset();
            if (cornerOnly && !inCorner(world, feet, player.getBoundingBox(), bed)) return null;

            // Existing defense blocks are not part of the enclosure we maintain.
            origin = feet;
            for (int height = 0; height < 2; height++) {
                for (final Direction side : Direction.Plane.HORIZONTAL) {
                    openings.add(feet.above(height).relative(side));
                }
            }
            openings.add(feet.above(2));
        }
        openings.removeIf(pos -> !world.getBlockState(pos).canBeReplaced());
        for (final BlockPos pos : placed) {
            if (world.getBlockState(pos).canBeReplaced() && !openings.contains(pos)) {
                openings.addFirst(pos);
            }
        }
        if (openings.isEmpty()) return null;

        final int slot = BuildingBlocks.find(player, Mode.SILENT, stack -> !stack.is(Items.TNT));
        if (slot < 0) return null;
        final BlockPos roof = feet.above(2);
        for (final BlockPos target : openings) {
            if (world.isOutsideBuildHeight(target) || !world.getWorldBorder().isWithinBounds(target)) continue;
            BlockHitResult hit = BlockSupport.find(world, target, player.getEyePosition(),
                    player.blockInteractionRange(), raycast, null).hit();
            if (hit == null && !triedRoofSupport && target.equals(roof)
                    && world.isUnobstructed(null, Shapes.block().move(roof))) {
                hit = roofSupport(player, roof, raycast);
            }
            if (hit != null) {
                final BlockPos fill = hit.getBlockPos().relative(hit.getDirection());
                return new Placement(fill, hit.getLocation(), hit.getDirection(),
                        player.getInventory().getItem(slot).getItem(), slot);
            }
        }
        return null;
    }

    private static @Nullable BlockHitResult roofSupport(LocalPlayer player, BlockPos roof, boolean raycast) {
        // A diagonal block at roof height needs a single connecting block before we can cap the player.
        final Level world = player.level();
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final BlockPos bridge = roof.relative(side);
            if (!world.getWorldBorder().isWithinBounds(bridge) || !world.getBlockState(bridge).canBeReplaced()) continue;
            final BlockHitResult hit = BlockSupport.horizontal(world, bridge, player.getEyePosition(),
                    player.blockInteractionRange(), raycast);
            if (hit != null) return hit;
        }
        return null;
    }

    boolean repairing(BlockPos target) {
        return placed.contains(target);
    }

    void finish(BlockPos target, boolean success) {
        if (!openings.remove(target)) {
            triedRoofSupport = true;
        }
        if (success) {
            placed.add(target);
        } else {
            placed.remove(target);
        }
    }

    void forget(BlockPos pos) {
        placed.remove(pos);
        openings.remove(pos);
    }

    void reset() {
        origin = null;
        triedRoofSupport = false;
        openings.clear();
        placed.clear();
    }

    static boolean inCorner(BlockGetter world, BlockPos feet, AABB body, BlockPos bed) {
        final AABB contact = body.inflate(0.01, 0, 0.01);
        boolean x = false;
        boolean z = false;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final Direction.Axis axis = side.getAxis();
            if ((bed.get(axis) - feet.get(axis)) * side.getAxisDirection().getStep() < 0) continue;
            for (int height = 0; height < 2; height++) {
                final BlockPos pos = feet.above(height).relative(side);
                if (!contact.intersects(pos) || !world.getBlockState(pos).isCollisionShapeFullBlock(world, pos)) continue;
                if (axis == Direction.Axis.X) {
                    x = true;
                } else {
                    z = true;
                }
                break;
            }
        }
        return x && z;
    }
}
