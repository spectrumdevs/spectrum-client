/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class SpeedTest implements FabricClientGameTest {
    private final List<ServerboundMovePlayerPacket> movement = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final ModuleManager modules = ModuleManager.getInstance();
            final Speed speed = modules.find(Speed.class).orElseThrow();
            final List<Setting<?>> settings = speed.groups().getFirst().settings();
            final EnumSetting<?> mode = (EnumSetting<?>) settings.getFirst();
            final DoubleSetting multiplier = (DoubleSetting) settings.get(1);
            context.getInput().lookAt(0, 0);
            context.getInput().holdKey(options -> options.keyUp);
            try {
                context.waitTicks(20);
                final double walking = moveOneTick(context).horizontalDistance();
                if (walking <= 0 || !multiplier.isVisible()) {
                    throw new AssertionError("Expected walking input and the Vanilla multiplier");
                }
                context.runOnClient(client -> modules.setEnabled(speed, true));
                for (final double factor : new double[]{0, 0.5, 1, 2, 10, 10}) {
                    context.runOnClient(client -> multiplier.set(factor));
                    final Vec3 step = moveOneTick(context);
                    if (Math.abs(step.horizontalDistance() - walking * factor) > 0.0001 || step.y != 0) {
                        throw new AssertionError("Expected " + factor + " times " + walking + ", moved " + step);
                    }
                }

                context.runOnClient(client -> multiplier.set(0D));
                context.getInput().holdKey(options -> options.keyJump);
                final Vec3 jump = moveOneTick(context);
                context.getInput().releaseKey(options -> options.keyJump);
                context.getInput().releaseKey(options -> options.keyUp);
                if (jump.horizontalDistance() != 0 || Math.abs(jump.y - LivingEntity.BASE_JUMP_POWER) > 0.0001) {
                    throw new AssertionError("Zero speed should still allow a normal jump: " + jump);
                }
                context.waitFor(client -> client.player.onGround(), 20);

                context.runOnClient(client -> {
                    selectMode(mode, "Grim");
                    EventManager.getInstance().register(this);
                });
                if (multiplier.isVisible()) {
                    throw new AssertionError("Multiplier should be hidden in Grim mode");
                }
                checkGrim(context);
            } finally {
                context.getInput().releaseKey(options -> options.keyUp);
                context.getInput().releaseKey(options -> options.keyJump);
                context.runOnClient(client -> {
                    EventManager.getInstance().unregister(this);
                    modules.setEnabled(speed, false);
                    mode.reset();
                    multiplier.reset();
                });
            }
        }
    }

    @Subscribe
    private void onMovement(MovementPacketSentEvent event) {
        movement.add(event.packet());
    }

    private void checkGrim(ClientGameTestContext context) {
        context.getInput().holdKey(options -> options.keyUp);
        final Vec3 first = moveOneTick(context);
        final double afterFirst = context.computeOnClient(client -> client.player.getDeltaMovement().z);
        if (first.y <= 0 || first.z <= 0.2 || Math.abs(afterFirst - first.z * 0.546) > 0.0001) {
            throw new AssertionError("Expected a normal sprint jump, got " + first + " then " + afterFirst);
        }

        context.waitFor(client -> client.player.onGround(), 20);
        final double landed = context.computeOnClient(client -> client.player.getDeltaMovement().z);
        final Vec3 pause = moveOneTick(context);
        if (pause.lengthSqr() != 0 || context.computeOnClient(client -> client.player.getDeltaMovement().z) != landed) {
            throw new AssertionError("The pause must preserve position and momentum");
        }
        final Vec3 jump = moveOneTick(context);
        final double afterJump = context.computeOnClient(client -> client.player.getDeltaMovement().z);
        if (jump.y <= 0 || jump.z < landed + 0.2 || Math.abs(afterJump - jump.z * 0.91) > 0.0001) {
            throw new AssertionError("Expected sprint boost and air friction, got " + jump + " then " + afterJump);
        }
        context.getInput().holdKey(options -> options.keyJump);
        context.waitFor(client -> client.player.onGround(), 20);
        if (moveOneTick(context).lengthSqr() != 0) {
            throw new AssertionError("Holding jump must not skip the pause on the next landing");
        }
        context.getInput().releaseKey(options -> options.keyJump);
        context.getInput().releaseKey(options -> options.keyUp);
        if (moveOneTick(context).y > 0) {
            throw new AssertionError("Releasing forward during the pause should cancel the pending jump");
        }

        context.runOnClient(client -> {
            for (int i = 1; i + 1 < movement.size(); i++) {
                final ServerboundMovePlayerPacket packet = movement.get(i);
                if (movement.get(i - 1).isOnGround() && !packet.isOnGround() && !packet.hasPosition()
                        && movement.get(i + 1).hasPosition() && !movement.get(i + 1).isOnGround()) return;
            }
            throw new AssertionError("Expected one positionless airborne packet between landing and takeoff");
        });
    }

    private static Vec3 moveOneTick(ClientGameTestContext context) {
        final Vec3 from = context.computeOnClient(client -> client.player.position());
        context.waitTick();
        return context.computeOnClient(client -> client.player.position().subtract(from));
    }

    private static <E extends Enum<E>> void selectMode(EnumSetting<E> mode, String name) {
        mode.set(mode.choices().stream()
                .filter(choice -> choice.toString().equalsIgnoreCase(name)).findFirst().orElseThrow());
    }
}
