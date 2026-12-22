/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.disabler.modes;

import best.spectrum.client.event.IncomingPlayerTeleportEvent;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.impl.misc.modules.disabler.ViaProtocol;
import best.spectrum.client.module.setting.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.util.Mth;

/* This is originally not our work, it may have been tweaked compared to the original implementation but the method remains the same */
public final class GrimDisabler {
    private static final int FAR_X = -33554432;
    private static final int MOVES_NEEDED = 3;
    private static final int BURST = 10;
    private static final double MIN_MOVEMENT_SQUARED = 0.0009D;

    private final BooleanSetting dropSetbacks;
    private final BooleanSetting disableOnGround;
    private int activeProtocol = -1;
    private int moves;
    private int burstLeft;
    private int sinceLast;
    private double lastX;
    private double lastY;
    private double lastZ;
    private boolean havePosition;
    private boolean wasMoving;
    private float lastHeading;

    public GrimDisabler(BooleanSetting dropSetbacks, BooleanSetting disableOnGround) {
        this.dropSetbacks = dropSetbacks;
        this.disableOnGround = disableOnGround;
    }

    public void onTick(Minecraft minecraft) {
        if (!isActive(minecraft)) {
            return;
        }

        LocalPlayer player = minecraft.player;
        double dx = player.getX() - player.xo;
        double dz = player.getZ() - player.zo;
        boolean moving = dx * dx + dz * dz >= MIN_MOVEMENT_SQUARED;
        if (moving) {
            float heading = (float) Math.toDegrees(Math.atan2(-dx, dz));
            if (wasMoving && Math.abs(Mth.wrapDegrees(heading - lastHeading)) > 45F) {
                burstLeft = BURST;
            }
            lastHeading = heading;
        } else if (wasMoving) {
            burstLeft = BURST;
        }
        wasMoving = moving;

        if (moves < MOVES_NEEDED) {
            return;
        }
        sinceLast++;
        if (burstLeft > 0) {
            burstLeft--;
        } else if (sinceLast < BURST) {
            return;
        }
        sendPair(minecraft.level, minecraft.gameMode, player);
    }

    public void onMovementPacketSent(ServerboundMovePlayerPacket packet) {
        if (!isActive(Minecraft.getInstance())) {
            return;
        }
        if (!packet.hasPosition()) {
            if (moves >= MOVES_NEEDED) {
                burstLeft = BURST;
            }
            return;
        }

        double x = packet.getX(lastX);
        double y = packet.getY(lastY);
        double z = packet.getZ(lastZ);
        double dx = x - lastX;
        double dy = y - lastY;
        double dz = z - lastZ;
        boolean strongMove = havePosition && dx * dx + dy * dy + dz * dz >= MIN_MOVEMENT_SQUARED;
        lastX = x;
        lastY = y;
        lastZ = z;
        havePosition = true;
        if (strongMove) {
            moves++;
        } else if (moves >= MOVES_NEEDED) {
            burstLeft = BURST;
        }
    }

    public void onIncomingTeleport(IncomingPlayerTeleportEvent event) {
        if (!isActive(Minecraft.getInstance())) {
            return;
        }
        if (event.packet().id() < 0 && dropSetbacks.get()) {
            event.cancel();
            return;
        }
        moves = 0;
        burstLeft = BURST;
    }

    public void reset() {
        activeProtocol = -1;
        moves = 0;
        burstLeft = BURST;
        sinceLast = 0;
        lastX = 0D;
        lastY = 0D;
        lastZ = 0D;
        havePosition = false;
        wasMoving = false;
        lastHeading = 0F;
    }

    private boolean isActive(Minecraft minecraft) {
        int protocol = -1;
        if (minecraft.player != null && minecraft.level != null && minecraft.gameMode != null
                && minecraft.getConnection() != null
                && (!disableOnGround.get() || !minecraft.player.onGround())) {
            protocol = ViaProtocol.targetProtocol(minecraft.getConnection().getConnection());
        }
        if (!ViaProtocol.isSupported(protocol)) {
            if (activeProtocol != -1) {
                reset();
            }
            return false;
        }
        if (activeProtocol != protocol) {
            reset();
            activeProtocol = protocol;
        }
        return true;
    }

    private void sendPair(ClientLevel level, MultiPlayerGameMode gameMode, LocalPlayer player) {
        BlockPos feet = player.blockPosition();
        if (!level.getBlockState(feet).isAir()) {
            return;
        }

        sinceLast = 0;
        send(level, gameMode, feet);
        send(level, gameMode, new BlockPos(FAR_X, feet.getY() - 1, feet.getZ()));
    }

    private void send(ClientLevel level, MultiPlayerGameMode gameMode, BlockPos position) {
        ((MultiPlayerGameModeInvoker) gameMode).spectrum$startPrediction(level, sequence ->
                new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        position, Direction.UP, sequence));
    }
}
