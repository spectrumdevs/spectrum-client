/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.spearkill;

import best.spectrum.client.event.ClientTickEndEvent;
import best.spectrum.client.event.EntityDamageEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.impl.combat.modules.spearkill.modes.SpearKillVanilla;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.SettingGroup;

public final class SpearKill extends Module {
    private static final double MAX_CHARGE_SPEED = 390D;

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Spear charge method")
            .defaultValue(Mode.VANILLA)
            .build();
    private final BooleanSetting players = BooleanSetting.builder("players")
            .description("Players as targets")
            .defaultValue(false)
            .build();
    private final BooleanSetting hostiles = BooleanSetting.builder("hostiles")
            .description("Hostile mobs as targets")
            .defaultValue(true)
            .build();
    private final DoubleSetting range = DoubleSetting.builder("range")
            .description("Maximum target distance in blocks")
            .defaultValue(24D)
            .bounds(0D, 33D)
            .visibleWhen(this::hasTargets)
            .build();
    private final DoubleSetting fov = DoubleSetting.builder("FOV")
            .description("Maximum angle from the crosshair in degrees")
            .defaultValue(15D)
            .bounds(0D, 180D)
            .visibleWhen(this::hasTargets)
            .build();
    private final DoubleSetting speed = DoubleSetting.builder("charge-speed")
            .description("Maximum charge speed in blocks per second")
            .defaultValue(MAX_CHARGE_SPEED)
            .bounds(0D, MAX_CHARGE_SPEED)
            .visibleWhen(this::hasTargets)
            .build();
    private final BooleanSetting returnToStart = BooleanSetting.builder("return-to-start")
            .description("Return to the starting position after a hit")
            .defaultValue(true)
            .build();
    private final SpearKillVanilla vanilla;

    public SpearKill() {
        super("SpearKill", "Automatically charge at targets with a spear");

        final SpearKillVanilla.Options options = new SpearKillVanilla.Options(
                this::isEnabled, players, hostiles, range, fov, speed, returnToStart);
        vanilla = new SpearKillVanilla(options);

        addSettings(mode, range, speed, fov, returnToStart);
        addGroup(SettingGroup.builder("targets")
                .add(players)
                .add(hostiles)
                .build());
    }

    private boolean hasTargets() {
        return players.get() || hostiles.get();
    }

    @Subscribe
    private void onSendMovement(SendMovementPacketsEvent.Pre event) {
        implementation().onSendMovement(event);
    }

    @Subscribe
    private void onClientTickEnd(ClientTickEndEvent event) {
        implementation().onClientTickEnd(event);
    }

    @Subscribe
    private void onDamage(EntityDamageEvent event) {
        implementation().onDamage(event);
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        implementation().onWorldChange(event);
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        implementation().onTeleport(event);
    }

    @Override
    protected void onDisable() {
        implementation().onDisable();
    }

    private SpearKillVanilla implementation() {
        return switch (mode.get()) {
            case VANILLA -> vanilla;
        };
    }
}
