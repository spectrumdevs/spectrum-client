/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.rotation;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.RotationRequestEvent.Request;
import best.spectrum.client.module.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import org.jspecify.annotations.Nullable;

public final class RotationManager {
    private static final RotationManager INSTANCE = new RotationManager();

    private @Nullable LocalPlayer player;
    private @Nullable Request active;
    private @Nullable Rotation lastSent;
    private Runnable discardMotion = () -> {};
    private long silentChangedNanos;
    private long generation;

    RotationManager() {
    }

    public static RotationManager getInstance() {
        return INSTANCE;
    }

    public static boolean canRotate(Minecraft minecraft) {
        final LocalPlayer player = minecraft.player;
        return player != null && minecraft.level != null && minecraft.gameMode != null
                && player.level() == minecraft.level && player.connection.hasClientLoaded()
                && !minecraft.isPaused() && minecraft.gui.overlay() == null
                && !(minecraft.gui.screen() instanceof LevelLoadingScreen)
                && !player.isRemoved() && player.isAlive() && !player.isSpectator();
    }

    public void update(Minecraft minecraft) {
        final LocalPlayer current = minecraft.player;
        trackPlayer(current);
        if (!canRotate(minecraft)) {
            resolve(null);
            return;
        }

        final RotationRequestEvent event = new RotationRequestEvent(current, owner());
        EventManager.getInstance().post(event);
        final Request winner = event.winner();
        if (winner == null || !winner.owner().isEligibleForEvents()) {
            resolve(null);
            return;
        }

        resolve(winner);
        if (winner.mode() == RotationMode.CAMERA) {
            current.setYRot(winner.rotation().yaw());
            current.setXRot(winner.rotation().pitch());
            current.setOldRot();
        }
    }

    void resolve(@Nullable Request next) {
        final boolean lockChanged = mouseOwner(active) != mouseOwner(next);
        if (isSilent(active) != isSilent(next)) {
            silentChangedNanos = System.nanoTime();
        }
        active = next;
        if (lockChanged) {
            discardMotion.run();
        }
    }

    public void onMouseLockChanged(Runnable discardMotion) {
        this.discardMotion = discardMotion;
    }

    public boolean isMouseLocked() {
        return mouseOwner(active) != null;
    }

    private static boolean isSilent(@Nullable Request request) {
        return request != null && request.mode() == RotationMode.SILENT;
    }

    private static @Nullable Module mouseOwner(@Nullable Request request) {
        return request != null && request.mode() == RotationMode.CAMERA && request.lockMouse() ? request.owner() : null;
    }

    public @Nullable Module owner() {
        return active == null ? null : active.owner();
    }

    public boolean owns(Module owner) {
        return active != null && active.owner() == owner;
    }

    public void retargetAfterMovement(Module owner, Rotation target, boolean hasMovementInput) {
        if (!owns(owner) || !isSilent(active)) return;
        // Vanilla already applied directional input using this yaw. Pitch can still follow the new eye position.
        final Rotation rotation = hasMovementInput ? new Rotation(active.rotation().yaw(), target.pitch()) : target;
        active = new Request(owner, rotation, active.mode(), active.priority(), active.movementFix(), active.lockMouse());
    }

    public void release(Module owner) {
        if (owns(owner)) {
            resolve(null);
        }
    }

    public @Nullable Rotation resolved() {
        return active == null ? null : active.rotation();
    }

    public @Nullable Rotation lastSent() {
        return lastSent;
    }

    public @Nullable Rotation silentRotation() {
        return isSilent(active) ? lastSent : null;
    }

    public long silentChangedNanos() {
        return silentChangedNanos;
    }

    public long generation() {
        return generation;
    }

    public void reset() {
        resolve(null);
        player = null;
        lastSent = null;
        silentChangedNanos = 0L;
        generation++;
    }

    private void trackPlayer(@Nullable LocalPlayer current) {
        if (player == current) return;
        if (player != null) {
            reset();
        }
        player = current;
    }

    public void trackSentRotation(LocalPlayer current, @Nullable Rotation rotation) {
        trackPlayer(current);
        if (rotation != null && !rotation.equals(lastSent)) {
            lastSent = rotation;
            if (isSilent(active)) {
                silentChangedNanos = System.nanoTime();
            }
        }
    }

    public float movementYaw(LocalPlayer current, float yaw) {
        return current == player && isSilent(active) ? active.rotation().yaw() : yaw;
    }

    public float movementPitch(LocalPlayer current, float pitch) {
        return current == player && isSilent(active) ? active.rotation().pitch() : pitch;
    }

    public Input movementInput(ClientInput source, Input input) {
        if (player == null || source != player.input || !isSilent(active)
                || !active.movementFix() || player.isPassenger()) return input;

        return correct(input, player.getYRot(), active.rotation().yaw());
    }

    static Input correct(Input input, float cameraYaw, float silentYaw) {
        final int forward = Boolean.compare(input.forward(), input.backward());
        final int left = Boolean.compare(input.left(), input.right());
        if (forward == 0 && left == 0) {
            return new Input(false, false, false, false, input.jump(), input.shift(), false);
        }

        // Round the intended direction in the silent player's frame to the nearest of eight WASD directions.
        final double angle = Math.atan2(left, forward) + Math.toRadians(silentYaw - cameraYaw);
        final int direction = (int) Math.round(angle * 4D / Math.PI) & 7;
        final boolean up = direction <= 1 || direction == 7;
        return new Input(up, direction >= 3 && direction <= 5, direction >= 1 && direction <= 3,
                direction >= 5, input.jump(), input.shift(), up && input.sprint());
    }
}
