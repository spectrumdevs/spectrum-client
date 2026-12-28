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
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.mining.BreakManager;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import best.spectrum.client.util.rotation.RotationMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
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
    private @Nullable Module silentOwner;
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
        silentOwner = null;
        predictions.clear();
    }

    public void blockUpdate(ClientLevel level, BlockPos pos, BlockState state, boolean reconciled) {
        if (Minecraft.getInstance().level == level) {
            predictions.update(pos, state.canBeReplaced(), reconciled);
        }
    }

    public void onRejected(BlockPos target, Runnable action) {
        predictions.onRejected(target, action);
    }

    public static boolean canUse(Minecraft minecraft, LocalPlayer player) {
        return RotationManager.canRotate(minecraft) && minecraft.getCameraEntity() == player
                && minecraft.gui.screen() == null && minecraft.isWindowActive() && minecraft.mouseHandler.isMouseGrabbed()
                && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isPassenger() && !player.isUsingItem() && !player.isHandsBusy()
                // A higher-priority placement can interrupt a managed break during input arbitration.
                && (!minecraft.gameMode.isDestroying() || BreakManager.getInstance().isBreaking());
    }

    public static boolean canUseOffhand(LocalPlayer player) {
        if (player.getOffhandItem().isEmpty()) return false;
        final ItemStack main = player.getMainHandItem();
        return main.isEmpty() || main.isItemEnabled(player.level().enabledFeatures())
                && (player.getCooldowns().isOnCooldown(main) || passive(main));
    }

    static boolean passive(ItemStack stack) {
        // Don't fire a projectile, use a bucket or start an item action just to discover whether it passes.
        return (stack.getItem().getClass() == Item.class || stack.is(Items.MACE))
                && !stack.has(DataComponents.CONSUMABLE) && !stack.has(DataComponents.EQUIPPABLE)
                && !stack.has(DataComponents.BLOCKS_ATTACKS) && !stack.has(DataComponents.KINETIC_WEAPON)
                && !stack.has(DataComponents.BLOCK_TRANSFORMER);
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onRotation(RotationRequestEvent event) {
        final LocalPlayer player = event.player();
        if (generation != rotations.generation()) {
            if (active != null) release(active.owner());
            if (returning != null) release(returning.owner());
            attemptedTick = -1;
            generation = rotations.generation();
        }

        final PlacementRequestEvent requests = new PlacementRequestEvent(player);
        EventManager.getInstance().post(requests);
        final Request previous = active != null ? active : returning;
        active = requests.winner();
        if (active == null) {
            if (previous != null && returning == null) {
                returning = previous;
                holdUntil = player.tickCount + previous.turn().holdTicks();
            }
            returnToCamera(event);
            return;
        }

        if (previous != null && previous.owner() != active.owner()) releaseSlot(previous.owner());
        returning = null;
        final Turn turn = active.turn();
        if (turn.aim() == Aim.SILENT) {
            event.request(active.owner(), placementTurn(active, player), RotationMode.SILENT,
                    turn.priority(), turn.movementFix(), false);
        }
    }

    private Rotation placementTurn(Request request, LocalPlayer player) {
        final Rotation from = start(player);
        final Placement placement = request.placement();
        if (request.usesCurrentAim()) {
            // Keep a valid look instead of centering the same face again as the player moves.
            final Vec3 eye = player.getEyePosition();
            final Vec3 end = eye.add(Entity.calculateViewVector(from.pitch(), from.yaw()).scale(request.range()));
            final BlockHitResult hit = player.level().clip(new ClipContext(eye, end,
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (placement.matches(hit)) return from;
        }
        return step(from, placement.rotation(player), request.turn().speed());
    }

    private void returnToCamera(RotationRequestEvent event) {
        if (returning == null) return;
        final LocalPlayer player = event.player();
        if (!rotations.owns(returning.owner()) || !canUse(Minecraft.getInstance(), player)) {
            release(returning.owner());
            return;
        }
        final Rotation start = start(player);
        final Rotation camera = nearest(start, new Rotation(player.getYRot(), player.getXRot()));
        final Turn turn = returning.turn();
        // A gap between successive faces is common while jumping across an edge.
        final boolean holding = player.tickCount < holdUntil && !player.onGround();
        if (!holding) releaseSlot(returning.owner());
        final Rotation step = holding ? start : step(start, camera, turn.speed());
        if (player.tickCount >= holdUntil && step.equals(camera)) {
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
        if (returning != null && !rotations.owns(returning.owner())) release(returning.owner());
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
        releaseSlot(owner);
    }

    // Vanilla syncs the selected slot before we know whether the next click needs the same block.
    public boolean keepSilentSlot(Minecraft minecraft) {
        return silentOwner != null && rotations.owns(silentOwner) && canUse(minecraft, minecraft.player);
    }

    private void releaseSlot(Module owner) {
        HotbarManager.getInstance().release(owner);
        if (silentOwner != owner) return;
        silentOwner = null;
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.gameMode != null) {
            ((MultiPlayerGameModeInvoker) minecraft.gameMode).spectrum$ensureHasSentCarriedItem();
        }
    }

    public Result place(Module owner, Minecraft minecraft) {
        return place(owner, minecraft, true);
    }

    public Result place(Module owner, Minecraft minecraft, boolean raycast) {
        final LocalPlayer player = minecraft.player;
        final Request request = active;
        if (request == null || !controls(owner) || !canUse(minecraft, player)
                || minecraft.gameMode.isDestroying() || attemptedTick == player.tickCount) {
            return Result.DEFERRED;
        }

        // Vanilla picks before travel, from the position and sneak state reported on the preceding tick.
        if (request.usesCurrentAim() && (!positionMatches(reportedPosition, player.position())
                || player.getLastSentInput().shift() != player.isShiftKeyDown())) return Result.DEFERRED;
        final Rotation aim = request.usesCurrentAim() ? rotations.resolved() : rotations.lastSent();
        if (aim == null) return Result.DEFERRED;

        final Placement placement = request.placement();
        final Inventory inventory = player.getInventory();
        // Vanilla processes number keys between planning and this click.
        if (request.usesCurrentAim() && placement.slot() == Inventory.SLOT_OFFHAND && !canUseOffhand(player))
            return Result.DEFERRED;
        final ItemStack stack = inventory.getItem(placement.slot());
        if (!stack.is(placement.item()) || player.getCooldowns().isOnCooldown(stack)
                || !stack.isItemEnabled(minecraft.level.enabledFeatures())) return Result.DEFERRED;

        final float yaw = player.getYRot();
        final float pitch = player.getXRot();
        try {
            // Vanilla buckets raycast again inside use(), using the player's actual angles.
            player.setYRot(aim.yaw());
            player.setXRot(aim.pitch());
            final BlockHitResult hit = pick(player, request, stack, raycast);
            if (hit == null) return Result.DEFERRED;

            final InteractionHand hand = placement.slot() == Inventory.SLOT_OFFHAND
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            final boolean success = HotbarManager.getInstance().use(owner, inventory, placement.slot(), request.swap(),
                    request.swapBack(), () -> true, () -> interact(minecraft, request, hand, stack, hit));
            if (!success) return attemptedTick == player.tickCount ? Result.FAILED : Result.DEFERRED;
            if (request.usesCurrentAim() && request.swap() == Mode.SILENT && hand == InteractionHand.MAIN_HAND) {
                silentOwner = owner;
            }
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

    private @Nullable BlockHitResult pick(LocalPlayer player, Request request, ItemStack stack, boolean raycast) {
        final double range = request.range();
        final Placement placement = request.placement();
        final Direction face = placement.face();
        final HitResult ray;
        if (!raycast && stack.getItem() instanceof BlockItem && face != null) {
            final BlockPos support = placement.target().relative(face.getOpposite());
            if (!BlockSupport.usable(player.level(), support, player.level().getBlockState(support))) return null;
            ray = new BlockHitResult(placement.point(), face, support, false);
        } else {
            ray = stack.getItem() instanceof BlockItem && !request.usesCurrentAim()
                    ? LocalPlayer.pick(player, range, player.entityInteractionRange(), 1F)
                    : player.raycastHitResult(1F, player);
        }
        if (!(ray instanceof BlockHitResult hit) || hit.isWorldBorderHit()) return null;

        // An empty bucket picks up the source, but the normal crosshair can hit the block behind it.
        final boolean collecting = stack.is(Items.BUCKET);
        final BlockHitResult clicked = collecting
                ? Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.SOURCE_ONLY) : hit;
        // Use vanilla reach for the current crosshair. Follow-up plans also have a configured range.
        if (!placement.matches(clicked) || !player.isWithinBlockInteractionRange(clicked.getBlockPos(),
                request.usesCurrentAim() ? 0 : 1)
                || !player.level().getWorldBorder().isWithinBounds(clicked.getBlockPos())) return null;
        if (!collecting && !player.getEyePosition().closerThan(hit.getLocation(), range)) return null;
        if (stack.getItem() instanceof BlockItem && !predictions.usable(hit.getBlockPos())) return null;
        return hit;
    }

    static @Nullable BlockState placementState(LocalPlayer player, BlockPos target, InteractionHand hand,
                                               ItemStack stack, BlockHitResult hit) {
        if (!(stack.getItem() instanceof BlockItem block) || !block.getBlock().isEnabled(player.level().enabledFeatures())
                || player.level().isOutsideBuildHeight(target)
                || !player.level().getWorldBorder().isWithinBounds(target)) return null;
        final BlockPlaceContext click = new BlockPlaceContext(player, hand, stack, hit);
        if (!click.canPlace()) return null;
        final BlockPlaceContext context = block.updatePlacementContext(click);
        if (context == null || !context.getClickedPos().equals(target)) return null;
        // Vanilla checks survival and entity overlap against the actual shape for this click.
        return block.getPlacementState(context);
    }

    private boolean interact(Minecraft minecraft, Request request, InteractionHand hand, ItemStack stack,
                             BlockHitResult hit) {
        final LocalPlayer player = minecraft.player;
        final Placement placement = request.placement();
        BlockState expected = null;
        if (stack.getItem() instanceof BlockItem) {
            expected = placementState(player, placement.target(), hand, stack, hit);
            if (expected == null || stack.is(Items.LADDER) && expected.getValue(LadderBlock.FACING) != placement.face())
                return false;
        }

        attemptedTick = player.tickCount;
        if (hand == InteractionHand.OFF_HAND && request.usesCurrentAim()) {
            // Even an empty main hand gets first use of the clicked block in Minecraft.startUseItem.
            if (!(useHand(minecraft, InteractionHand.MAIN_HAND, hit, false) instanceof InteractionResult.Pass))
                return false;
        }
        if (!(useHand(minecraft, hand, hit, request.swap() == Mode.SILENT) instanceof InteractionResult.Success))
            return false;
        if (expected != null) {
            // A support can consume a successful interaction without placing the held block.
            if (!minecraft.level.getBlockState(placement.target()).is(expected.getBlock())) return false;
            predictions.placed(placement.target(), hit.getBlockPos());
        }
        return true;
    }

    private static InteractionResult useHand(Minecraft minecraft, InteractionHand hand, BlockHitResult hit,
                                             boolean silent) {
        final LocalPlayer player = minecraft.player;
        final ItemStack stack = player.getItemInHand(hand);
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
        if (!(result instanceof InteractionResult.Success success)) return result;
        final boolean predicted = success.swingSource() == InteractionResult.SwingSource.PREDICTED;
        if (predicted) {
            player.swing(hand, swing, false);
        }
        final boolean consumed = !stack.isEmpty() && (count != stack.getCount() || player.hasInfiniteMaterials());
        if (!silent && (useItem || predicted && consumed)) {
            player.itemUsed(hand);
        }
        return result;
    }
}
