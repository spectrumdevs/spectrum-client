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

// TODO: Clean up and simplify this code
public final class SpearKill extends Module {
    private static final double MAX_CHARGE_SPEED = 390D;

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Server mode for SpearKill")
            .defaultValue(Mode.VANILLA)
            .build();
    private final BooleanSetting players = BooleanSetting.builder("players")
            .description("Target players")
            .defaultValue(false)
            .build();
    private final BooleanSetting hostiles = BooleanSetting.builder("hostiles")
            .description("Target hostile mobs, including angry endermen")
            .defaultValue(true)
            .build();
    private final DoubleSetting range = DoubleSetting.builder("range")
            .description("Maximum distance in blocks when locking on")
            .defaultValue(24D)
            .bounds(0D, 33D)
            .build();
    private final DoubleSetting fov = DoubleSetting.builder("FOV")
            .description("Maximum angle in degrees from where you are looking when locking on")
            .defaultValue(15D)
            .bounds(0D, 180D)
            .build();
    private final DoubleSetting speed = DoubleSetting.builder("charge-speed")
            .description("Maximum charge movement in blocks per second")
            .defaultValue(MAX_CHARGE_SPEED)
            .bounds(0D, MAX_CHARGE_SPEED)
            .build();
    private final BooleanSetting returnToStart = BooleanSetting.builder("return-to-start")
            .description("Return to your starting position after a hit")
            .defaultValue(true)
            .build();
    private final SpearKillVanilla vanilla;

    public SpearKill() {
        super("SpearKill", "Automatically charges at players with a spear");

        SpearKillVanilla.Options options = new SpearKillVanilla.Options(
                this::isEnabled, players, hostiles, range, fov, speed, returnToStart);
        vanilla = new SpearKillVanilla(options);

        // TODO: Create a default General group instead of having to declare it manually.
        addGroup(SettingGroup.builder("general")
                .add(mode)
                .add(range)
                .add(speed)
                .add(fov)
                .add(returnToStart)
                .build()
        );
        addGroup(SettingGroup.builder("targets")
                .add(players)
                .add(hostiles)
                .build()
        );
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
