/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.disabler;

import best.spectrum.client.event.IncomingPlayerTeleportEvent;
import best.spectrum.client.event.MovementPacketSentEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.impl.misc.modules.disabler.modes.GrimDisabler;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.SettingGroup;

public final class Disabler extends Module {
    private enum Mode {
        GRIM;
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Disabler mode")
            .defaultValue(Mode.GRIM)
            .build();
    private final BooleanSetting dropSetbacks = BooleanSetting.builder("drop-setbacks")
            .description("Ignore player teleports with a negative ID")
            .defaultValue(true)
            .build();
    private final BooleanSetting disableOnGround = BooleanSetting.builder("disable-on-ground")
            .description("Pause the disabler while on the ground")
            .defaultValue(true)
            .build();
    private final GrimDisabler grim = new GrimDisabler(dropSetbacks, disableOnGround);

    public Disabler() {
        super("Disabler", "Sends packets for the selected disabler mode");

        addSettings(mode);
        addGroup(SettingGroup.builder("grim")
                .visibleWhen(() -> mode.get() == Mode.GRIM)
                .add(dropSetbacks)
                .add(disableOnGround)
                .build());
    }

    @Subscribe
    private void onTick(TickEvent.Post event) {
        implementation().onTick(event.minecraft());
    }

    @Subscribe
    private void onMovementPacketSent(MovementPacketSentEvent event) {
        implementation().onMovementPacketSent(event.packet());
    }

    @Subscribe
    private void onIncomingTeleport(IncomingPlayerTeleportEvent event) {
        implementation().onIncomingTeleport(event);
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        implementation().reset();
    }

    @Override
    protected void onEnable() {
        implementation().reset();
    }

    @Override
    protected void onDisable() {
        implementation().reset();
    }

    private GrimDisabler implementation() {
        return switch (mode.get()) {
            case GRIM -> grim;
        };
    }
}
