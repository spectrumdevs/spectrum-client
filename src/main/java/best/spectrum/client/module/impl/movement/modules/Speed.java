/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.movement.modules;

import best.spectrum.client.event.PlayerTravelEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

public final class Speed extends Module {
    private enum Mode {
        VANILLA, GRIM
    }

    private enum GrimStep {
        START, AIRBORNE, PAUSED
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Movement method")
            .defaultValue(Mode.VANILLA)
            .onChange(this::reset)
            .build();
    private final DoubleSetting multiplier = DoubleSetting.builder("multiplier")
            .description("Horizontal speed multiplier")
            .defaultValue(1D).bounds(0D, 10D).step(0.1D).precision(1)
            .visibleWhen(() -> mode.get() == Mode.VANILLA)
            .build();

    private int lastTick;
    private GrimStep grimStep = GrimStep.START;

    public Speed() {
        super("Speed", "Adjust horizontal movement speed");
        addSettings(mode, multiplier);
    }

    public Vec3 adjustMovement(LocalPlayer player, Vec3 movement) {
        if (mode.get() != Mode.VANILLA || player.isPassenger() || player.getAbilities().flying || player.onClimbable()) {
            return movement;
        }

        // Scale this step only. Minecraft carries the unscaled velocity into the next tick.
        final double factor = multiplier.get();
        return factor == 1D ? movement : movement.multiply(factor, 1D, factor);
    }

    public static Input movementInput(ClientInput source, Input input) {
        if (!input.forward() || input.backward() || input.shift()) return input;
        final ModuleManager modules = ModuleManager.getInstance();
        final Speed speed = modules.active(Speed.class).orElse(null);
        if (speed == null || speed.mode.get() != Mode.GRIM || modules.active(Flight.class).isPresent()) return input;

        final LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.input != source || !canHop(player)) return input;

        // Let vanilla decide sprint eligibility, but don't let a held jump preempt the pause.
        final boolean pause = player.onGround() && speed.grimStep == GrimStep.AIRBORNE;
        return new Input(true, false, input.left(), input.right(), input.jump() && !pause, false, true);
    }

    private static boolean canHop(LocalPlayer player) {
        return !player.isPassenger() && !player.getAbilities().flying && !player.isFallFlying()
                && !player.onClimbable() && !player.isInLiquid() && !player.horizontalCollision;
    }

    @Subscribe
    private void onPlayerTravel(PlayerTravelEvent event) {
        if (mode.get() != Mode.GRIM) return;
        final LocalPlayer player = event.player();
        if (!canHop(player) || !player.isSprinting() || player.isShiftKeyDown() || event.input().z <= 0D) {
            reset();
            return;
        }

        if (player.tickCount != lastTick + 1) {
            grimStep = GrimStep.START;
        }
        lastTick = player.tickCount;
        if (player.onGround() && grimStep == GrimStep.AIRBORNE) {
            // Skip travel to preserve landing momentum. Vanilla sends just the changed ground state.
            player.setOnGround(false);
            event.cancel();
            grimStep = GrimStep.PAUSED;
        } else if (player.onGround() || grimStep == GrimStep.PAUSED) {
            // After the pause the sprint impulse is normal, but travel uses air friction.
            if (player.getDeltaMovement().y <= 0D) {
                player.jumpFromGround();
            }
            grimStep = GrimStep.AIRBORNE;
        }
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        reset();
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        grimStep = GrimStep.START;
    }
}
