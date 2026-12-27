/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v1_20_3to1_20_5.packet.ServerboundPackets1_20_5;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.Protocol1_21To1_21_2;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.storage.ClientVehicleStorage;
import com.viaversion.viaversion.protocols.v1_21to1_21_2.storage.ProtocolStorables1_21_2;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class MountFly extends Module {
    private static final double START_SPEED = 0.4D;
    private static final double SPEED_INCREMENT = 0.02D;

    private enum Mode {
        DOUBLE_STEER {
            @Override
            public String toString() {
                return "DoubleSteer";
            }
        }
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Mount flight mode")
            .defaultValue(Mode.DOUBLE_STEER)
            .build();
    private final DoubleSetting maxSpeed = DoubleSetting.builder("max-speed")
            .description("Maximum horizontal speed in blocks per tick")
            .defaultValue(1D).bounds(START_SPEED, 10D).precision(2)
            .visibleWhen(() -> mode.get() == Mode.DOUBLE_STEER)
            .build();
    private final BooleanSetting drop = BooleanSetting.builder("drop")
            .description("Lower the mount at regular intervals")
            .defaultValue(true)
            .visibleWhen(() -> mode.get() == Mode.DOUBLE_STEER)
            .build();
    private final DoubleSetting dropDistance = DoubleSetting.builder("drop-distance")
            .description("Distance to drop in blocks")
            .defaultValue(0.05D).bounds(0.03D, 1D).step(0.01D).precision(2)
            .visibleWhen(this::isDropEnabled)
            .build();
    private final IntSetting dropInterval = IntSetting.builder("drop-interval")
            .description("Ticks between drops")
            .defaultValue(40).bounds(1, 200).step(1)
            .visibleWhen(this::isDropEnabled)
            .build();

    private LivingEntity mount;
    private double horizontalSpeed;
    private int ticksSinceDrop;

    public MountFly() {
        super("MountFly", "Fly while riding a mount");
        addSettings(mode, maxSpeed, drop, dropDistance, dropInterval);
    }

    private boolean isDropEnabled() {
        return mode.get() == Mode.DOUBLE_STEER && drop.get();
    }

    @Subscribe
    private void onTick(TickEvent.Pre event) {
        final LocalPlayer player = event.minecraft().player;
        if (mount != null && (player == null || mount.getControllingPassenger() != player)) {
            mount = null;
        }
    }

    @Subscribe
    private void onMovementSent(SendMovementPacketsEvent.Post event) {
        final LocalPlayer player = event.player();
        if (mode.get() != Mode.DOUBLE_STEER || !(player.getRootVehicle() instanceof LivingEntity vehicle)
                || vehicle.getControllingPassenger() != player) return;

        if (FabricLoader.getInstance().isModLoaded("viafabricplus")) {
            ViaSteering.send(player.connection.getConnection(), vehicle.getId());
        }
    }

    @Override
    protected void onDisable() {
        if (mount != null && mount.getControllingPassenger() instanceof LocalPlayer) {
            mount.setDeltaMovement(Vec3.ZERO);
        }
        mount = null;
    }

    public void travel(LivingEntity mount, LocalPlayer rider) {
        if (mount != this.mount) {
            this.mount = mount;
            horizontalSpeed = 0D;
            ticksSinceDrop = 0;
        }

        final Vec2 movement = rider.input.getMoveVector();
        final double length = Math.hypot(movement.x, movement.y);
        // ViaFabricPlus can supply full input on both axes for older protocols.
        final double scale = tickSpeed(length > 0D) / Math.max(1D, length);
        final double y = (rider.input.keyPresses.sprint() ? -0.1D : 0D) - tickDrop();
        final Vec3 velocity = new Vec3(movement.x * scale, y, movement.y * scale)
                .yRot(-rider.getYRot() * Mth.DEG_TO_RAD);
        mount.setDeltaMovement(velocity);
        mount.move(MoverType.SELF, velocity);
        mount.resetFallDistance();
    }

    double tickSpeed(boolean moving) {
        horizontalSpeed = moving ? Math.clamp(horizontalSpeed + SPEED_INCREMENT, START_SPEED, maxSpeed.get()) : 0D;
        return horizontalSpeed;
    }

    private double tickDrop() {
        if (!isDropEnabled()) {
            ticksSinceDrop = 0;
            return 0D;
        }
        if (++ticksSinceDrop < dropInterval.get()) return 0D;

        ticksSinceDrop = 0;
        return dropDistance.get();
    }

    private static final class ViaSteering {
        private static void send(Connection connection, int vehicleId) {
            final UserConnection user = ViaFabricPlus.api().protocolTranslation().userConnection(connection);
            if (user == null) return;

            // Read Via's input after it translates the rider's look and before the vehicle move.
            user.getChannel().eventLoop().execute(() -> {
                if (!user.getProtocolInfo().getPipeline().contains(Protocol1_21To1_21_2.class)) return;

                final ProtocolStorables1_21_2 storage = user.storables(Protocol1_21To1_21_2.class);
                final ClientVehicleStorage vehicle = storage.clientVehicleStorage();
                if (vehicle == null || vehicle.vehicleId() != vehicleId) return;

                final PacketWrapper input = PacketWrapper.create(ServerboundPackets1_20_5.PLAYER_INPUT, user);
                input.write(Types.FLOAT, vehicle.sidewaysMovement());
                input.write(Types.FLOAT, vehicle.forwardMovement());
                input.write(Types.BYTE, vehicle.flags());
                input.sendToServer(Protocol1_21To1_21_2.class);
            });
        }
    }
}
