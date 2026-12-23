/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.PlacementRequestEvent.Request;
import best.spectrum.client.event.PlacementRequestEvent.Turn;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import best.spectrum.client.util.rotation.RotationMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

public final class PlacementManager {
    public enum Aim {
        SILENT, NONE
    }

    public enum Result {
        DEFERRED, FAILED, SUCCESS
    }

    private static final PlacementManager INSTANCE = new PlacementManager();

    private final RotationManager rotations = RotationManager.getInstance();
    private final PlacementPredictions predictions = new PlacementPredictions();
    private @Nullable Vec3 reportedPosition;
    private @Nullable Request active;
    private @Nullable Request returning;
    private int holdUntil;
    private long generation = -1;
    private int attemptedTick = -1;

    private PlacementManager() {
    }

    public static PlacementManager getInstance() {
        return INSTANCE;
    }

    @Subscribe
    private void onMovementSent(MovementPacketSentEvent event) {
        final ServerboundMovePlayerPacket packet = event.packet();
        if (packet.hasPosition()) {
            reportedPosition = new Vec3(packet.getX(0), packet.getY(0), packet.getZ(0));
        }
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        reportedPosition = event.current();
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        reportedPosition = null;
        predictions.clear();
    }

    public void blockUpdate(ClientLevel level, BlockPos pos, BlockState state, boolean reconciled) {
        if (Minecraft.getInstance().level == level) {
            predictions.update(pos, state.canBeReplaced(), reconciled);
        }
    }

    public static boolean canUse(Minecraft minecraft, LocalPlayer player) {
        return RotationManager.canRotate(minecraft) && minecraft.getCameraEntity() == player
                && minecraft.gui.screen() == null && minecraft.isWindowActive() && minecraft.mouseHandler.isMouseGrabbed()
                && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isPassenger() && !player.isUsingItem() && !player.isHandsBusy()
                && !minecraft.gameMode.isDestroying();
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onRotation(RotationRequestEvent event) {
        final LocalPlayer player = event.player();
        if (generation != rotations.generation()) {
            if (active != null) release(active.owner());
            returning = null;
            attemptedTick = -1;
            generation = rotations.generation();
        }

        final PlacementRequestEvent requests = new PlacementRequestEvent(player);
        EventManager.getInstance().post(requests);
        final Request previous = active;
        active = requests.winner();
        if (previous != null && (active == null || previous.owner() != active.owner())) {
            HotbarManager.getInstance().release(previous.owner());
            if (active == null && rotations.owns(previous.owner())) {
                returning = previous;
                holdUntil = player.tickCount + previous.turn().holdTicks();
            }
        }
        if (active == null) {
            returnToCamera(event);
            return;
        }

        returning = null;
        final Turn turn = active.turn();
        if (turn.aim() == Aim.SILENT) {
            final Rotation target = active.placement().rotation(player);
            event.request(active.owner(), step(start(player), target, turn.speed()), RotationMode.SILENT,
                    turn.priority(), turn.movementFix(), false);
        }
    }

    private void returnToCamera(RotationRequestEvent event) {
        if (returning == null) return;
        final LocalPlayer player = event.player();
        final Rotation camera = nearest(start(player), new Rotation(player.getYRot(), player.getXRot()));
        final Turn turn = returning.turn();
        final Rotation step = step(start(player), camera, turn.speed());
        if (!rotations.owns(returning.owner()) || !canUse(Minecraft.getInstance(), player)
                || player.tickCount >= holdUntil && step.equals(camera)) {
            returning = null;
            return;
        }
        event.request(returning.owner(), step, RotationMode.SILENT, turn.priority(), turn.movementFix(), false);
    }

    private Rotation start(LocalPlayer player) {
        final Rotation sent = rotations.lastSent();
        return sent != null ? sent : new Rotation(player.getYRot(), player.getXRot());
    }

    private static Rotation nearest(Rotation start, Rotation target) {
        final float difference = target.yaw() - start.yaw();
        if (Math.abs(difference) <= 180F) return target;
        // Keep the last step continuous when the face crosses the +/-180 degree seam.
        return new Rotation(start.yaw() + Mth.wrapDegrees(difference), target.pitch());
    }

    static Rotation step(Rotation start, Rotation target, double speed) {
        final float yaw = Mth.wrapDegrees(target.yaw() - start.yaw());
        final float pitch = target.pitch() - start.pitch();
        final double distance = Math.hypot(yaw, pitch);
        if (distance <= speed) return nearest(start, target);
        final float scale = (float) (speed / distance);
        return new Rotation(start.yaw() + yaw * scale, start.pitch() + pitch * scale);
    }

    static Rotation adjustPitch(Rotation start, float yaw, float pitch, double speed) {
        // Movement has already used the yaw portion of this tick's turn.
        final double turned = Mth.wrapDegrees(yaw - start.yaw());
        final float limit = (float) Math.sqrt(Math.max(0, speed * speed - turned * turned));
        return new Rotation(yaw, Math.clamp(pitch, start.pitch() - limit, start.pitch() + limit));
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onInput(PostHotbarInputEvent event) {
        // Another controller can win or block rotations after requests have been collected.
        final LocalPlayer player = event.minecraft().player;
        if (active != null && (player == null || !controls(active.owner())
                || !active.swap().allows(player.getInventory(), active.placement().slot()))) {
            release(active.owner());
        }
    }

    @Subscribe
    private void onMovement(SendMovementPacketsEvent.Pre event) {
        final Request request = active;
        final LocalPlayer player = event.player();
        if (request == null || request.followUp() == null || !rotations.owns(request.owner())
                || generation != rotations.generation()
                || !canUse(Minecraft.getInstance(), player)) return;

        // The next click may target a support predicted by this tick's useItemOn.
        final Placement next = request.followUp().apply(player);
        if (next == null) return;
        final double speed = request.turn().speed();
        final boolean moving = player.xxa != 0 || player.zza != 0;
        final float yaw = rotations.movementYaw(player, player.getYRot());
        final Rotation adjusted = moving
                ? adjustPitch(start(player), yaw, next.pitchAtYaw(player.getEyePosition(), yaw), speed)
                : step(start(player), next.rotation(player), speed);
        rotations.retargetAfterMovement(request.owner(), adjusted, moving);
    }

    public boolean takesPriorityOver(int priority) {
        final Request request = active != null ? active : returning;
        return request != null && request.turn().priority() > priority;
    }

    public boolean controls(Module owner) {
        return active != null && active.owner() == owner && generation == rotations.generation()
                && (active.turn().aim() == Aim.SILENT ? rotations.owns(owner) : rotations.owner() == null);
    }

    public void release(Module owner) {
        if (active != null && active.owner() == owner) {
            active = null;
        }
        if (returning != null && returning.owner() == owner) {
            returning = null;
        }
        rotations.release(owner);
        HotbarManager.getInstance().release(owner);
    }

    public Result place(Module owner, Minecraft minecraft) {
        final LocalPlayer player = minecraft.player;
        final Request request = active;
        if (request == null || !controls(owner) || !canUse(minecraft, player) || attemptedTick == player.tickCount)
            return Result.DEFERRED;

        // Vanilla picks before travel, from the position and sneak state reported on the preceding tick.
        if (request.usesCurrentAim() && (!positionMatches(reportedPosition, player.position())
                || player.getLastSentInput().shift() != player.isShiftKeyDown())) return Result.DEFERRED;
        final Rotation aim = request.usesCurrentAim() ? rotations.resolved() : rotations.lastSent();
        if (aim == null) return Result.DEFERRED;

        final Placement placement = request.placement();
        final Inventory inventory = player.getInventory();
        final ItemStack stack = inventory.getItem(placement.slot());
        if (!stack.is(placement.item()) || player.getCooldowns().isOnCooldown(stack)
                || !stack.isItemEnabled(minecraft.level.enabledFeatures())) return Result.DEFERRED;

        final float yaw = player.getYRot();
        final float pitch = player.getXRot();
        try {
            // Vanilla buckets raycast again inside use(), using the player's actual angles.
            player.setYRot(aim.yaw());
            player.setXRot(aim.pitch());
            final BlockHitResult hit = pick(player, request, stack);
            if (hit == null) return Result.DEFERRED;

            final InteractionHand hand = placement.slot() == Inventory.SLOT_OFFHAND
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            final boolean success = HotbarManager.getInstance().use(owner, inventory, placement.slot(), request.swap(),
                    request.swapBack(), () -> true, () -> interact(minecraft, request, hand, stack, hit));
            if (!success) return attemptedTick == player.tickCount ? Result.FAILED : Result.DEFERRED;
            return Result.SUCCESS;
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    static boolean positionMatches(@Nullable Vec3 reported, Vec3 current) {
        // LocalPlayer.sendPosition omits position changes up to this distance.
        return reported != null && reported.distanceToSqr(current) <= Mth.square(2.0E-4);
    }

    private @Nullable BlockHitResult pick(LocalPlayer player, Request request, ItemStack stack) {
        final double range = request.range();
        final HitResult ray = stack.getItem() instanceof BlockItem && !request.usesCurrentAim()
                ? LocalPlayer.pick(player, range, player.entityInteractionRange(), 1F)
                : player.raycastHitResult(1F, player);
        if (!(ray instanceof BlockHitResult hit) || hit.isWorldBorderHit()) return null;

        // An empty bucket picks up the source, but the normal crosshair can hit the block behind it.
        final boolean collecting = stack.is(Items.BUCKET);
        final BlockHitResult clicked = collecting
                ? Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.SOURCE_ONLY) : hit;
        // Use vanilla reach for the current crosshair. Follow-up plans also have a configured range.
        if (!request.placement().matches(clicked) || !player.isWithinBlockInteractionRange(clicked.getBlockPos(),
                request.usesCurrentAim() ? 0 : 1)
                || !player.level().getWorldBorder().isWithinBounds(clicked.getBlockPos())) return null;
        if (!collecting && !player.getEyePosition().closerThan(hit.getLocation(), range)) return null;
        if (stack.getItem() instanceof BlockItem && !predictions.usable(hit.getBlockPos())) return null;
        return hit;
    }

    private boolean interact(Minecraft minecraft, Request request, InteractionHand hand, ItemStack stack,
                             BlockHitResult hit) {
        final LocalPlayer player = minecraft.player;
        final Placement placement = request.placement();
        BlockState expected = null;
        if (stack.getItem() instanceof BlockItem block) {
            final BlockPos target = placement.target();
            final BlockPlaceContext context = new BlockPlaceContext(player, hand, stack, hit);
            if (!context.canPlace() || !context.getClickedPos().equals(target)
                    || minecraft.level.isOutsideBuildHeight(target)
                    || !minecraft.level.getWorldBorder().isWithinBounds(target)) return false;
            expected = block.getBlock().getStateForPlacement(context);
            if (expected == null || stack.is(Items.LADDER) && expected.getValue(LadderBlock.FACING) != placement.face()
                    || !expected.canSurvive(minecraft.level, target)
                    || !minecraft.level.isUnobstructed(expected, target, CollisionContext.placementContext(player)))
                return false;
        }

        attemptedTick = player.tickCount;
        final SwingAnimation swing = stack.getInteractAnimation();
        final int count = stack.getCount();
        InteractionResult result = InteractionResult.PASS;
        if (hit.getType() == HitResult.Type.BLOCK) {
            result = minecraft.gameMode.useItemOn(player, hand, hit);
        }
        final boolean useItem = result instanceof InteractionResult.Pass && !stack.isEmpty();
        if (useItem) {
            result = minecraft.gameMode.useItem(player, hand);
        }
        if (!(result instanceof InteractionResult.Success success)) return false;
        final boolean predicted = success.swingSource() == InteractionResult.SwingSource.PREDICTED;
        if (predicted) {
            player.swing(hand, swing, false);
        }
        final boolean consumed = !stack.isEmpty() && (count != stack.getCount() || player.hasInfiniteMaterials());
        if (request.swap() != Mode.SILENT && (useItem || predicted && consumed)) {
            player.itemUsed(hand);
        }
        if (expected != null) {
            // A support can consume a successful interaction without placing the held block.
            if (!minecraft.level.getBlockState(placement.target()).is(expected.getBlock())) return false;
            predictions.placed(placement.target(), hit.getBlockPos());
        }
        return true;
    }
}
