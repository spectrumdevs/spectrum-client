/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.event.PlayerAbilitiesUpdatedEvent;
import best.spectrum.client.event.PlayerTravelEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

public final class Flight extends Module {
    private static final int ANTI_KICK_INTERVAL = 20;
    private static final int ANTI_KICK_DURATION = 3;
    private static final double ANTI_KICK_DROP = 0.04D;
    private static final double FLOATING_THRESHOLD = -0.03125D;
    private static final double MAX_ANTI_KICK_RETURN_SQUARED = 99D;

    private enum Mode {
        CREATIVE,
        VELOCITY
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("How flight movement is applied")
            .defaultValue(Mode.VELOCITY)
            .build();
    private final FloatSetting horizontal = FloatSetting.builder("horizontal-speed")
            .description("Horizontal flight speed")
            .defaultValue(0.1F)
            .bounds(0F, 10F)
            .precision(2)
            .build();
    private final FloatSetting vertical = FloatSetting.builder("vertical-speed")
            .description("Vertical flight speed")
            .defaultValue(0.1F)
            .bounds(0F, 10F)
            .precision(2)
            .build();
    private final BooleanSetting cancelVelocity = BooleanSetting.builder("cancel-velocity")
            .description("Cancels your velocity on disable")
            .defaultValue(true)
            .build();
    private final BooleanSetting antiKick = BooleanSetting.builder("anti-kick")
            .description("Prevent getting kicked on vanilla & paper")
            .defaultValue(true)
            .build();

    private LocalPlayer creativePlayer;
    private boolean previousMayFly;
    private boolean previousFlying;
    private float previousFlyingSpeed;
    private LocalPlayer antiKickPlayer;
    private double lastPacketY;
    private int antiKickTicks;
    private int antiKickTicksLeft;

    public Flight() {
        super("Flight", "Various ways of flying around");
        addSettings(mode, horizontal, vertical, cancelVelocity, antiKick);
    }

    @Subscribe
    private void onTick(TickEvent.Pre event) {
        final LocalPlayer player = event.minecraft().player;
        if (creativePlayer != null && (creativePlayer != player || mode.get() != Mode.CREATIVE)) {
            restoreAbilities();
        }
        if (player == null || mode.get() != Mode.CREATIVE) {
            return;
        }

        final Abilities abilities = player.getAbilities();
        if (creativePlayer == null) {
            creativePlayer = player;
            rememberAbilities(abilities);
        }
        abilities.mayfly = true;
        abilities.flying = true;
        abilities.setFlyingSpeed(horizontal.get());
    }

    @Subscribe
    private void onPlayerAbilitiesUpdated(PlayerAbilitiesUpdatedEvent event) {
        if (creativePlayer == event.player()) {
            rememberAbilities(creativePlayer.getAbilities());
        }
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onRotationRequest(RotationRequestEvent event) {
        // Velocity flight consumes the original keys relative to the camera and bypasses vanilla travel.
        if (!controlsCreativeFlight(event.player())) {
            event.preserveMovementInput();
        }
    }

    @Subscribe(phase = EventPhase.LATE)
    private void applyAntiKick(SendMovementPacketsEvent.Pre event) {
        final LocalPlayer player = event.player();
        if (!antiKick.get() || !player.isAlive() || player.onGround() || player.isPassenger()
                || player.isSpectator() || player.isInWater() || player.isInLava() || player.isFallFlying()) {
            resetAntiKick();
            return;
        }
        if (antiKickPlayer != player) {
            resetAntiKick();
            antiKickPlayer = player;
            lastPacketY = player.getY();
        }
        if (++antiKickTicks < ANTI_KICK_INTERVAL && antiKickTicksLeft == 0) {
            return;
        }
        if (antiKickTicksLeft == 0) {
            antiKickTicksLeft = ANTI_KICK_DURATION;
        }

        final double y = lastPacketY - ANTI_KICK_DROP;
        // Leave room to restore the normal pose next tick, including the player's ongoing movement.
        final Vec3 restoreMovement = player.getDeltaMovement().add(0D, player.getY() - y, 0D);
        if (restoreMovement.lengthSqr() > MAX_ANTI_KICK_RETURN_SQUARED
                || !player.level().noCollision(player, player.getBoundingBox().expandTowards(0D, y - player.getY(), 0D))) {
            resetAntiKick();
            return;
        }

        // A server tick must observe descent. Restoring Y in the same tick would undo the reset.
        event.replaceWith(new ServerboundMovePlayerPacket.PosRot(player.getX(), y, player.getZ(),
                player.getYRot(), player.getXRot(), false, player.horizontalCollision));
        antiKickTicksLeft--;
    }

    @Subscribe
    private void onMovementPacketSent(MovementPacketSentEvent event) {
        if (antiKickPlayer == null || !event.packet().hasPosition()) {
            return;
        }
        final double y = event.packet().getY(lastPacketY);
        if (y - lastPacketY < FLOATING_THRESHOLD) {
            antiKickTicks = 0;
        }
        lastPacketY = y;
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        resetAntiKick();
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        restoreAbilities();
        resetAntiKick();
    }

    @Override
    protected void onEnable() {
        resetAntiKick();
    }

    @Override
    protected void onDisable() {
        restoreAbilities();
        resetAntiKick();
        final LocalPlayer player = Minecraft.getInstance().player;
        if (cancelVelocity.get() && player != null) {
            player.setDeltaMovement(Vec3.ZERO);
        }
    }

    private void resetAntiKick() {
        antiKickPlayer = null;
        lastPacketY = 0D;
        antiKickTicks = 0;
        antiKickTicksLeft = 0;
    }

    private void rememberAbilities(Abilities abilities) {
        previousMayFly = abilities.mayfly;
        previousFlying = abilities.flying;
        previousFlyingSpeed = abilities.getFlyingSpeed();
    }

    private void restoreAbilities() {
        if (creativePlayer == null) {
            return;
        }
        final Abilities abilities = creativePlayer.getAbilities();
        abilities.mayfly = previousMayFly;
        abilities.flying = previousFlying;
        abilities.setFlyingSpeed(previousFlyingSpeed);
        creativePlayer = null;
    }

    public boolean controlsCreativeFlight(LocalPlayer player) {
        return mode.get() == Mode.CREATIVE && creativePlayer == player;
    }

    public float verticalSpeed() {
        return vertical.get();
    }

    @Subscribe
    private void onPlayerTravel(PlayerTravelEvent event) {
        final LocalPlayer player = event.player();
        if (mode.get() != Mode.VELOCITY || player.isPassenger()) return;

        final Input input = player.input.keyPresses;
        double forward = (input.forward() ? 1D : 0D) - (input.backward() ? 1D : 0D);
        double strafe = (input.left() ? 1D : 0D) - (input.right() ? 1D : 0D);
        final double length = Math.hypot(forward, strafe);
        if (length > 0D) {
            forward /= length;
            strafe /= length;
        }
        final double yaw = Math.toRadians(player.getYRot());
        final double speed = horizontal.get();
        final double x = (strafe * Math.cos(yaw) - forward * Math.sin(yaw)) * speed;
        final double z = (forward * Math.cos(yaw) + strafe * Math.sin(yaw)) * speed;
        final double y = ((input.jump() ? 1D : 0D) - (input.shift() ? 1D : 0D)) * vertical.get();
        final Vec3 velocity = new Vec3(x, y, z);

        player.setDeltaMovement(velocity);
        player.move(MoverType.SELF, velocity);
        player.resetFallDistance();
        event.cancel();
    }
}
