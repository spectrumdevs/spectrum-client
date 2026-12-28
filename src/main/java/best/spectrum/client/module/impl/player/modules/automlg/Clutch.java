/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.automlg;

import best.spectrum.client.module.impl.player.modules.automlg.AutoMLG.Type;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.BlockSupport;
import best.spectrum.client.util.placement.Placement;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Set;

record Clutch(BlockPos landing, BlockPos target, Vec3 point, @Nullable Direction face, Item item, int slot) {
    private static final int LOOKAHEAD_TICKS = 10;

    static @Nullable Clutch find(LocalPlayer player, Set<Type> types, int minimumFallHeight,
                                 double range, boolean manual, Mode swap) {
        if (types.isEmpty()) return null;

        final Vec3 velocity = player.getDeltaMovement();
        final double safe = player.getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
        final double multiplier = player.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER);
        if (multiplier <= 0) return null;
        final double threshold = Math.max(minimumFallHeight, safe + 1 / multiplier);
        final double needed = threshold - player.fallDistance - 1.0E-6;
        final BlockPos cell = landing(player.level(), player.position(), velocity, needed);
        if (cell == null || !player.level().getWorldBorder().isWithinBounds(cell)
                || player.level().isOutsideBuildHeight(cell) || canLandSafely(player, needed)) return null;

        if (types.contains(Type.WATER)
                && !player.level().environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, cell)) {
            final double waterRange = Math.min(range, player.blockInteractionRange());
            final Clutch water = bucket(player, cell, Items.WATER_BUCKET, waterRange, manual, swap);
            if (water != null) return water;
        }
        // A fast fall can skip below the powder snow collision surface between ticks.
        if (types.contains(Type.POWDER_SNOW) && player.getY() >= cell.getY() + 0.9) {
            final Clutch snow = bucket(player, cell, Items.POWDER_SNOW_BUCKET, range, manual, swap);
            if (snow != null) return snow;
        }
        if (!types.contains(Type.LADDER)) return null;
        final int ladder = slot(player, Items.LADDER, swap);
        if (ladder < 0) return null;

        // A higher wall face is reachable earlier and can stop a fast fall above the floor.
        Clutch approach = null;
        for (int height = 2; height >= 0; height--) {
            final BlockPos pos = cell.above(height);
            if (pos.getY() > player.getY() || player.level().isOutsideBuildHeight(pos)
                    || !player.level().getBlockState(pos).canBeReplaced()) continue;
            for (final Direction side : Direction.Plane.HORIZONTAL) {
                final BlockPos wall = pos.relative(side);
                if (!player.level().getBlockState(wall).isFaceSturdy(player.level(), wall, side.getOpposite())) continue;
                final Clutch found = against(player, pos, pos, side, Items.LADDER, ladder, range, manual);
                if (found == null) continue;
                if (found.clearApproach(player)) return found;
                approach = found;
            }
        }

        // A new support needs another airborne tick to target its side with the ladder.
        if (player.getY() + velocity.y <= cell.getY()) return approach;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final BlockPos wall = cell.relative(side);
            if (!player.level().getBlockState(wall).canBeReplaced()) continue;
            final int support = supportSlot(player, wall, side.getOpposite(), swap);
            if (support < 0) continue;
            final Item block = player.getInventory().getItem(support).getItem();
            final Clutch backing = against(player, cell, wall, Direction.DOWN, block, support, range, manual);
            if (backing != null && backing.clearApproach(player)) return backing;
        }
        return approach;
    }

    private static boolean canLandSafely(LocalPlayer player, double remaining) {
        if (remaining <= 0) return false;
        // A corner landing can be safe even when the center ray hits the bottom of a gap.
        AABB box = player.getBoundingBox();
        if (!player.level().noCollision(player, box.expandTowards(0, -remaining, 0))) return true;

        final float yaw = RotationManager.getInstance().movementYaw(player, player.getYRot());
        final Vec3 input = new Vec3(player.xxa, 0, player.zza).yRot(-yaw * Mth.DEG_TO_RAD)
                .scale(player.isSprinting() ? 0.026 : 0.02);
        Vec3 velocity = player.getDeltaMovement();
        // Follow the current jump with vanilla collision clipping before taking over the keys.
        for (int tick = 0; tick < LOOKAHEAD_TICKS && remaining > 0; tick++) {
            final Vec3 step = velocity.add(input);
            final Vec3 moved = Entity.collideBoundingBox(player, step, box, player.level(), List.of());
            if (moved.y > step.y) return -moved.y < remaining;
            remaining += moved.y;
            box = box.move(moved);
            velocity = new Vec3(moved.x * 0.91F, (moved.y - player.getGravity()) * 0.98F, moved.z * 0.91F);
        }
        return false;
    }

    static @Nullable BlockPos landing(BlockGetter world, Vec3 feet, Vec3 velocity, double needed) {
        final double depth = Math.max(5, -velocity.y * LOOKAHEAD_TICKS);
        final Vec3 start = feet.add(velocity.x * 4, 0, velocity.z * 4);
        final BlockHitResult ground = world.clip(new ClipContext(start, start.add(0, -depth, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()));
        if (ground.getType() != HitResult.Type.BLOCK || ground.isInside() || ground.getDirection() != Direction.UP
                || feet.y - ground.getLocation().y < needed || !world.getFluidState(ground.getBlockPos()).isEmpty())
            return null;

        final BlockPos cell = ground.getBlockPos().above();
        final BlockState state = world.getBlockState(cell);
        if (!state.canBeReplaced() || !state.getFluidState().isEmpty() || state.is(Blocks.POWDER_SNOW)
                || state.is(BlockTags.FALL_DAMAGE_RESETTING)) return null;
        return cell;
    }

    private static int slot(LocalPlayer player, Item item, Mode swap) {
        return HotbarManager.find(player.getInventory(), swap,
                stack -> stack.is(item) && !player.getCooldowns().isOnCooldown(stack), true);
    }

    private static int supportSlot(LocalPlayer player, BlockPos wall, Direction facing, Mode swap) {
        return HotbarManager.find(player.getInventory(), swap, stack -> {
            if (player.getCooldowns().isOnCooldown(stack)) return false;
            if (!(stack.getItem() instanceof BlockItem block) || block.getBlock() instanceof FallingBlock) return false;
            final BlockState state = block.getBlock().defaultBlockState();
            return !state.hasBlockEntity() && state.getMenuProvider(player.level(), wall) == null
                    && state.isCollisionShapeFullBlock(player.level(), wall)
                    && state.isFaceSturdy(player.level(), wall, facing);
        }, true);
    }

    @Nullable Direction supportFace(BlockGetter world) {
        if (!(item instanceof BlockItem) || landing.equals(target) || !world.getBlockState(landing).canBeReplaced())
            return null;
        final Direction facing = ladderFacing();
        return facing != null && world.getBlockState(target).isFaceSturdy(world, target, facing) ? facing : null;
    }

    @Nullable Clutch ladderAfterSupport(LocalPlayer player, double range, boolean manual, Mode swap) {
        final Direction facing = supportFace(player.level());
        if (facing == null || player.getY() < landing.getY()) return null;

        final int ladder = slot(player, Items.LADDER, swap);
        if (ladder < 0) return null;
        return against(player, landing, landing, facing.getOpposite(), Items.LADDER, ladder, range, manual);
    }

    private static @Nullable Clutch bucket(LocalPlayer player, BlockPos cell, Item item, double range,
                                          boolean manual, Mode swap) {
        final int slot = slot(player, item, swap);
        if (slot < 0) return null;

        final Clutch floor = against(player, cell, cell, Direction.DOWN, item, slot, range, manual);
        if (floor != null && floor.inReach(player.getEyePosition(), range)) return floor;
        for (final Direction side : Direction.Plane.HORIZONTAL) {
            final Clutch wall = against(player, cell, cell, side, item, slot, range, manual);
            if (wall != null) return wall;
        }
        return floor;
    }

    private static @Nullable Clutch against(LocalPlayer player, BlockPos landing, BlockPos target, Direction side,
                                           Item item, int slot, double range, boolean manual) {
        final BlockPos anchor = target.relative(side);
        final BlockState state = player.level().getBlockState(anchor);
        if (!player.level().getWorldBorder().isWithinBounds(target)
                || state.isAir() || state.canBeReplaced() || state.hasBlockEntity()
                || state.getMenuProvider(player.level(), anchor) != null) return null;
        if (item == Items.WATER_BUCKET && !player.isShiftKeyDown()
                && state.getBlock() instanceof LiquidBlockContainer container
                && container.canPlaceLiquid(player, player.level(), anchor, state, Fluids.WATER.defaultFluidState()))
            return null;

        final Vec3 eye = player.getEyePosition();
        final Vec3 center = Vec3.atCenterOf(target);
        final double x = Math.clamp(eye.x, center.x - 0.46, center.x + 0.46);
        final double z = Math.clamp(eye.z, center.z - 0.46, center.z + 0.46);
        final Vec3 end;
        if (manual) {
            end = eye.add(player.getLookAngle().scale(range));
        } else if (side == Direction.DOWN) {
            // Aim just inside the nearest edge to reach a backing block as early as possible.
            final double top = anchor.getY() + state.getShape(player.level(), anchor).max(Direction.Axis.Y);
            if (!Double.isFinite(top)) return null;
            final Vec3 floor = new Vec3(x, top - 0.001, z);
            end = landing.equals(target) ? floor : supportAim(player, landing, target, floor, range);
        } else {
            // Look perpendicular to the wall so steering along it doesn't drift into the ladder.
            final Vec3 edge = center.relative(side, 0.501);
            final Vec3 face = new Vec3(side.getStepX() == 0 ? x : edge.x, center.y, side.getStepZ() == 0 ? z : edge.z);
            // A ray grazing the top can switch faces as the player's eye height changes.
            end = item == Items.LADDER && player.level().isEmptyBlock(target) && eye.closerThan(face, range)
                    ? face : face.add(0, 0.45, 0);
        }
        final BlockHitResult hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        // A water bucket empties above the plant, while a block item can replace it in place.
        if (item == Items.WATER_BUCKET && hit.getType() == HitResult.Type.BLOCK && !hit.isInside()
                && target.equals(hit.getBlockPos()) && hit.getDirection() == Direction.UP
                && !(player.level().getBlockState(target).getBlock() instanceof LiquidBlockContainer)
                && !player.level().isOutsideBuildHeight(target.above()) && player.level().isEmptyBlock(target.above())) {
            return new Clutch(landing, target.above(), hit.getLocation(), Direction.UP, item, slot);
        }
        final Clutch action = new Clutch(landing, target, hit.getLocation(), side.getOpposite(), item, slot);
        final boolean matches = action.matches(hit);
        if (manual || matches && action.inReach(eye, range)) return matches ? action : null;

        // Keep the planned ladder approach when possible, but use an exposed edge if it is the only click.
        final BlockHitResult edge = BlockSupport.raycast(player.level(), anchor, side.getOpposite(), eye, range);
        if (edge != null) return new Clutch(landing, target, edge.getLocation(), edge.getDirection(), item, slot);
        return matches ? action : null;
    }

    private static Vec3 supportAim(LocalPlayer player, BlockPos landing, BlockPos support, Vec3 floor, double range) {
        final Vec3 eye = player.getEyePosition();
        final double height;
        if (eye.distanceTo(floor) > range && !player.level().getBlockState(support).isAir()) {
            // The side of a replaceable plant can be in reach a tick before the floor.
            height = 0.975;
        } else {
            final BlockState cover = player.level().getBlockState(landing);
            if (cover.isAir()) return floor;
            final double top = cover.getShape(player.level(), landing).max(Direction.Axis.Y);
            if (!Double.isFinite(top)) return floor;
            height = Math.min(top + 0.02, 0.975);
        }

        // Clear the plant in front of the support while still passing through the future ladder face.
        final Vec3 edge = Vec3.atBottomCenterOf(landing).lerp(Vec3.atBottomCenterOf(support), 0.5).add(0, height, 0);
        if (eye.y <= edge.y) return floor;
        return eye.lerp(edge, (eye.y - floor.y) / (eye.y - edge.y));
    }

    boolean inReach(Vec3 eye, double range) {
        return eye.closerThan(point, range);
    }

    private @Nullable Direction ladderFacing() {
        if (item == Items.LADDER) return face;
        if (isBucket() || item == Items.BUCKET) return null;
        return Direction.getApproximateNearest(landing.getX() - target.getX(), 0, landing.getZ() - target.getZ());
    }

    boolean clearApproach(LocalPlayer player) {
        final Direction facing = ladderFacing();
        if (facing == null) return true;
        final AABB ladder = LadderBlock.SHAPES.get(facing).bounds().move(landing);
        final Vec3 velocity = player.getDeltaMovement();
        final AABB approach = player.getBoundingBox().expandTowards(velocity.x * 2, 0, velocity.z * 2);
        return !ladder.intersects(approach.minX, landing.getY(), approach.minZ,
                approach.maxX, landing.getY() + 1, approach.maxZ);
    }

    Input steer(LocalPlayer player, float yaw) {
        final Direction facing = ladderFacing();
        Vec3 center = Vec3.atBottomCenterOf(landing);
        if (facing != null) {
            final AABB ladder = LadderBlock.SHAPES.get(facing).bounds();
            center = center.relative(facing, Math.min(ladder.getXsize(), ladder.getZsize()) / 2);
        }
        final Vec3 velocity = player.getDeltaMovement();
        // Brake ahead of center. Crouching lowers the eyes for a wider placement window at high speeds.
        final double x = center.x - player.getX() - velocity.x * 4;
        final double z = center.z - player.getZ() - velocity.z * 4;
        final boolean crouch = velocity.y < -1.2 && clearApproach(player);
        if (x * x + z * z < 0.0009) return new Input(false, false, false, false, false, crouch, false);
        final double angle = Math.atan2(x, z) + Math.toRadians(yaw);
        final int direction = (int) Math.round(angle * 4 / Math.PI) & 7;
        return new Input(direction <= 1 || direction == 7, direction >= 3 && direction <= 5,
                direction >= 1 && direction <= 3, direction >= 5, false, crouch, false);
    }

    Placement placement() {
        return new Placement(target, point, face, item, slot);
    }

    boolean matches(BlockHitResult hit) {
        return placement().matches(hit);
    }

    boolean isBucket() {
        return item == Items.WATER_BUCKET || item == Items.POWDER_SNOW_BUCKET;
    }

    boolean present(LocalPlayer player) {
        final BlockState state = player.level().getBlockState(target);
        if (item == Items.WATER_BUCKET) return state.is(Blocks.WATER) && state.getFluidState().isSource();
        if (item == Items.POWDER_SNOW_BUCKET) return state.is(Blocks.POWDER_SNOW);
        return item == Items.LADDER && state.is(Blocks.LADDER);
    }

    Clutch pickup() {
        return new Clutch(landing, target, Vec3.atCenterOf(target), null, Items.BUCKET, slot);
    }
}
