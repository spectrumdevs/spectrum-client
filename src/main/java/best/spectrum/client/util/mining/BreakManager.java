/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.mining;

import best.spectrum.client.event.AttackEvent;
import best.spectrum.client.event.BlockInteractionEvent;
import best.spectrum.client.event.BlockInteractionEvent.Action;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.UseItemEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.rotation.BlockRaycast;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import best.spectrum.client.util.rotation.RotationMode;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;

public final class BreakManager {
    private static final BreakManager INSTANCE = new BreakManager();
    private static final int CONFIRMATION_TICKS = 20;

    private record Request(Module owner, BlockPos pos, BlockState state, int selectedSlot, boolean raycast,
                           @Nullable BlockPos second) {
    }

    private static final class MiningBlock {
        private final BlockPos pos;
        private final BlockState state;
        private Direction face;
        private int started = -1;
        private boolean stopped;
        private float progress;
        private int waitingTicks;

        private MiningBlock(BlockPos pos, BlockState state, Direction face) {
            this.pos = pos.immutable();
            this.state = state;
            this.face = face;
        }

        private void send(Minecraft client, ServerboundPlayerActionPacket.Action action) {
            ((MultiPlayerGameModeInvoker) client.gameMode).spectrum$startPrediction(client.level,
                    sequence -> new ServerboundPlayerActionPacket(action, pos, face, sequence));
        }

        private void update(LocalPlayer player) {
            if (started >= 0) {
                progress = Math.min(1, state.getDestroyProgress(player, player.level(), pos)
                        * (player.tickCount - started + 1));
            }
        }

        private boolean cleared(Minecraft client) {
            final BlockState current = client.level.getBlockState(pos);
            return current.isAir() || current == state.getFluidState().createLegacyBlock();
        }
    }

    private record DoubleMine(MiningBlock first, MiningBlock second) {
        private boolean accepts(Minecraft client, Request previous, Request next) {
            if (previous.owner() != next.owner() || previous.selectedSlot() != next.selectedSlot()
                    || previous.raycast() != next.raycast()) return false;
            if (next.pos().equals(first.pos)) {
                return previous.pos().equals(first.pos) && next.state() == first.state && second.pos.equals(next.second());
            }
            return next.pos().equals(second.pos) && next.state() == second.state && first.cleared(client);
        }
    }

    private final RotationManager rotations = RotationManager.getInstance();
    private final MiningTools tools = new MiningTools();
    private @Nullable Request requested;
    private @Nullable Request active;
    private @Nullable DoubleMine doubleMine;
    private @Nullable MiningBlock pending;
    private @Nullable Rotation previousAim;
    private boolean busy;
    private boolean mining;
    private float progress;

    private BreakManager() {
    }

    public static BreakManager getInstance() {
        return INSTANCE;
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onTick(TickEvent.Pre event) {
        requested = null;
        final Minecraft client = event.minecraft();
        if (pending != null) checkPending(client);
        busy = pressed(client.options.keyAttack) || pressed(client.options.keyUse)
                || pressed(client.options.keyDrop) || pressed(client.options.keySwapOffhand);
        if (active != null && !available(client)) release(active.owner());
    }

    private void checkPending(Minecraft client) {
        if (client.level == null || client.player == null || pending.cleared(client)) {
            pending = null;
            return;
        }
        // A rejected break must not stall later pairs. Only count ticks after the estimated break.
        if (doubleMine == null && pending.progress < 1) {
            pending.update(client.player);
        }
        if (pending.progress < 1 || ++pending.waitingTicks <= CONFIRMATION_TICKS) return;
        if (doubleMine != null) {
            // Leave the guard up for this input so the current target retries as a normal break.
            stop(client);
        } else {
            pending = null;
        }
    }

    private static boolean pressed(KeyMapping key) {
        return key.isDown() || ((KeyMappingAccessor) key).spectrum$pendingClicks() > 0;
    }

    public boolean available(Minecraft client) {
        return !busy && RotationManager.canRotate(client) && client.gui.screen() == null
                && client.isWindowActive() && client.mouseHandler.isMouseGrabbed()
                && client.getCameraEntity() == client.player && !client.player.isPassenger()
                && !client.player.isUsingItem() && !client.player.isHandsBusy()
                && (active != null || !client.gameMode.isDestroying());
    }

    public void request(RotationRequestEvent event, Module owner, BlockPos pos, int priority, boolean movementFix) {
        request(event, owner, pos, priority, movementFix, false);
    }

    public void request(RotationRequestEvent event, Module owner, BlockPos pos, int priority, boolean movementFix,
                        boolean raycast) {
        request(event, owner, pos, priority, movementFix, raycast, null);
    }

    public void request(RotationRequestEvent event, Module owner, BlockPos pos, int priority, boolean movementFix,
                        boolean raycast, @Nullable BlockPos second) {
        final LocalPlayer player = event.player();
        // Emergency placements reserve the turn even when mining takes priority over combat.
        if (!available(Minecraft.getInstance()) || PlacementManager.getInstance().takesPriorityOver(Math.min(priority, 0))
                || !player.isWithinBlockInteractionRange(pos, 0) || !player.level().getWorldBorder().isWithinBounds(pos)) {
            return;
        }

        final BlockState state = player.level().getBlockState(pos);
        if (state.isAir() || state.getDestroySpeed(player.level(), pos) < 0) return;
        final Vec3 eye = player.getEyePosition();
        final BlockHitResult hit = raycast
                ? new BlockRaycast(player.level(), eye, player.blockInteractionRange()).find(pos) : null;
        if (raycast && hit == null) return;
        final Vec3 offset = (hit == null ? Vec3.atCenterOf(pos) : hit.getLocation()).subtract(eye);
        final Vec2 angles = offset.rotation();
        final float yaw = offset.horizontalDistanceSqr() < 1E-8 ? player.getYRot() : angles.y;
        event.request(owner, new Rotation(yaw, angles.x), RotationMode.SILENT, priority, movementFix, false);
        if (event.winner() != null && event.winner().owner() == owner) {
            requested = new Request(owner, pos.immutable(), state, player.getInventory().getSelectedSlot(), raycast,
                    second == null || second.equals(pos) ? null : second.immutable());
        }
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onInput(PostHotbarInputEvent event) {
        final Minecraft client = event.minecraft();
        final Request next = requested;
        if (next == null || !valid(client, next)) {
            if (active != null) release(active.owner());
            if (next != null) rotations.release(next.owner());
            return;
        }
        if (active != null && active.owner() != next.owner()) release(active.owner());
        if (active != null && !active.equals(next)
                && (doubleMine == null || !doubleMine.accepts(client, active, next))) stop(client);
        active = next;
    }

    private boolean valid(Minecraft client, Request request) {
        return rotations.owns(request.owner()) && request.owner().isEligibleForEvents() && available(client)
                && client.player.getInventory().getSelectedSlot() == request.selectedSlot()
                && client.player.isWithinBlockInteractionRange(request.pos(), 0)
                && client.level.getWorldBorder().isWithinBounds(request.pos())
                && client.level.getBlockState(request.pos()) == request.state();
    }

    public boolean keepSilentSlot(Minecraft client) {
        tools.beginTick(client);
        return active != null && tools.holdsSlot(client.player.getInventory()) && available(client);
    }

    public boolean isBreaking() {
        return active != null;
    }

    public boolean isMining() {
        return mining;
    }

    public @Nullable BlockPos target(Module owner) {
        return active != null && active.owner() == owner ? active.pos() : null;
    }

    public float progress() {
        return progress;
    }

    public @Nullable BlockPos secondaryTarget(Module owner) {
        return active != null && active.owner() == owner && doubleMine != null
                && active.pos().equals(doubleMine.first().pos) && doubleMine.second().started >= 0
                ? doubleMine.second().pos : null;
    }

    public float secondaryProgress() {
        return doubleMine == null ? 0 : doubleMine.second().progress;
    }

    public boolean mine(Minecraft client, BooleanSupplier hold) {
        final Request request = active;
        if (request == null) return false;
        if (request != requested || !valid(client, request)) {
            release(request.owner());
            return false;
        }
        requested = null;
        // Input precedes movement. While walking, the last sent look is the previous tick's
        // aim for this same block. A new target can use vanilla's cooldown to turn.
        final Rotation sent = rotations.lastSent();
        final Rotation aim = rotations.resolved();
        final boolean aimed = sent != null && (sent.equals(aim) || sent.equals(previousAim));
        previousAim = aim;
        final MultiPlayerGameModeInvoker gameMode = (MultiPlayerGameModeInvoker) client.gameMode;
        if (!aimed && gameMode.spectrum$destroyDelay() == 0) return false;

        final BlockPos pos = request.pos();
        final BlockHitResult hit;
        if (request.raycast()) {
            hit = pick(client.player, pos, aim);
            if (hit == null) {
                release(request.owner());
                return false;
            }
        } else {
            final Vec3 center = Vec3.atCenterOf(pos);
            final Direction face = Direction.getApproximateNearest(client.player.getEyePosition().subtract(center));
            hit = new BlockHitResult(center, face, pos, false);
        }
        final HitResult previous = client.hitResult;
        final boolean continued;
        try {
            mining = true;
            client.hitResult = hit;
            final boolean bareHand = client.gameMode.isDestroying() && gameMode.spectrum$destroyingItem().isEmpty();
            final boolean second = doubleMine != null && pos.equals(doubleMine.second().pos);
            continued = tools.mine(request.owner(), client, pos, Action.CONTINUE_DESTROY,
                    Mode.SILENT, 0, bareHand, second, () -> {
                        if (doubleMine == null && pending == null && request.second() != null
                                && gameMode.spectrum$destroyDelay() == 0 && !client.gameMode.isDestroying()) {
                            doubleMine = pair(client, request, request.second(), hit.getDirection());
                        }
                        return doubleMine == null ? hold.getAsBoolean() : mineDouble(client, request, hit);
                    });
        } finally {
            client.hitResult = previous;
            mining = false;
        }
        if (active == request) {
            if (doubleMine != null) {
                progress = (pos.equals(doubleMine.first().pos) ? doubleMine.first() : doubleMine.second()).progress;
            } else {
                progress = continued && client.gameMode.isDestroying()
                        ? gameMode.spectrum$destroyProgress()
                        : client.level.getBlockState(pos) != request.state() ? 1 : 0;
            }
        }
        return continued;
    }

    private static @Nullable DoubleMine pair(Minecraft client, Request request, BlockPos second, Direction face) {
        final LocalPlayer player = client.player;
        // Vanilla only queues the first break when STOP arrives below 70% progress.
        if (player.getAbilities().instabuild
                || request.state().getDestroyProgress(player, client.level, request.pos()) >= 0.7F
                || !player.isWithinBlockInteractionRange(second, 0)
                || !client.level.getWorldBorder().isWithinBounds(second)
                || player.blockActionRestricted(client.level, request.pos(), client.gameMode.getPlayerMode())
                || player.blockActionRestricted(client.level, second, client.gameMode.getPlayerMode())) return null;

        final BlockState state = client.level.getBlockState(second);
        if (state.isAir() || state.getDestroySpeed(client.level, second) < 0
                || !MiningTools.canStartHidden(player, state, second)) return null;
        return new DoubleMine(new MiningBlock(request.pos(), request.state(), face), new MiningBlock(second, state, face));
    }

    private boolean mineDouble(Minecraft client, Request request, BlockHitResult hit) {
        final DoubleMine pair = doubleMine;
        final LocalPlayer player = client.player;
        final MiningBlock first = pair.first();
        final MiningBlock second = pair.second();
        if (client.level.getBlockState(second.pos) != second.state
                || !player.isWithinBlockInteractionRange(second.pos, 0)
                || !client.level.getWorldBorder().isWithinBounds(second.pos)
                || player.blockActionRestricted(client.level, request.pos(), client.gameMode.getPlayerMode())
                || player.blockActionRestricted(client.level, second.pos, client.gameMode.getPlayerMode())) {
            release(request.owner());
            return false;
        }

        final BlockInteractionEvent interaction = new BlockInteractionEvent(client, Action.CONTINUE_DESTROY);
        EventManager.getInstance().post(interaction);
        if (interaction.isCancelled()) {
            release(request.owner());
            return false;
        }
        // The server's delayed break cannot be aborted; keep aiming at the first until it is gone.
        if (request.raycast() && pick(player, request.pos(), rotations.lastSent()) == null) {
            if (first.started < 0) {
                doubleMine = null;
            }
            return true;
        }
        if (first.started < 0) {
            first.started = player.tickCount;
            first.send(client, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            first.send(client, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
            pending = first;
            second.started = player.tickCount;
            second.send(client, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        }
        first.update(player);
        second.update(player);
        if (request.pos().equals(second.pos) && !second.stopped && second.progress >= 1) {
            second.face = hit.getDirection();
            second.send(client, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
            second.stopped = true;
            pending = second;
        }
        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        return true;
    }

    private static @Nullable BlockHitResult pick(LocalPlayer player, BlockPos pos, @Nullable Rotation aim) {
        if (aim == null) return null;
        final float yaw = player.getYRot();
        final float pitch = player.getXRot();
        try {
            // Repeat vanilla's pick at input time so a new obstruction or entity cancels the click.
            player.setYRot(aim.yaw());
            player.setXRot(aim.pitch());
            final HitResult ray = player.raycastHitResult(1F, player);
            if (ray instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && !hit.isInside()
                    && !hit.isWorldBorderHit() && pos.equals(hit.getBlockPos())
                    && player.getEyePosition().closerThan(hit.getLocation(), player.blockInteractionRange())) return hit;
            return null;
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onAttack(AttackEvent.Pre event) {
        yieldAction();
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onUse(UseItemEvent.Pre event) {
        yieldAction();
    }

    private void yieldAction() {
        busy = true;
        if (active != null) release(active.owner());
    }

    public void release(Module owner) {
        if (requested != null && requested.owner() == owner) requested = null;
        rotations.release(owner);
        if (active == null || active.owner() != owner) return;
        final Minecraft client = Minecraft.getInstance();
        stop(client);
        active = null;
        if (tools.hasTool() && client.player != null && client.gameMode != null) {
            ((MultiPlayerGameModeInvoker) client.gameMode).spectrum$ensureHasSentCarriedItem();
        }
        tools.release();
    }

    private void stop(Minecraft client) {
        previousAim = null;
        progress = 0;
        if (doubleMine != null) {
            final MiningBlock second = doubleMine.second();
            if (client.player != null && client.level != null && second.started >= 0 && !second.stopped) {
                second.send(client, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK);
            }
            doubleMine = null;
        }
        if (client.gameMode != null && client.gameMode.isDestroying()) {
            client.gameMode.stopDestroyBlock();
        }
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        requested = null;
        active = null;
        doubleMine = null;
        pending = null;
        previousAim = null;
        tools.release();
        progress = 0;
    }
}
