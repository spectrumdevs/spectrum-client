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

public final class Disabler extends Module {
    private enum Mode {
        GRIM;
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Target anti-cheat")
            .defaultValue(Mode.GRIM)
            .build();
    private final BooleanSetting dropSetbacks = BooleanSetting.builder("drop-setbacks")
            .visibleWhen(() -> mode.get() == Mode.GRIM)
            .description("Ignored teleports with negative IDs")
            .defaultValue(true)
            .build();
    private final BooleanSetting disableOnGround = BooleanSetting.builder("disable-on-ground")
            .visibleWhen(() -> mode.get() == Mode.GRIM)
            .description("Only while airborne")
            .defaultValue(false)
            .build();
    private final GrimDisabler grim = new GrimDisabler(dropSetbacks, disableOnGround);

    public Disabler() {
        super("Disabler", "Prevent certain anti-cheat checks from occurring");

        addSettings(mode, dropSetbacks, disableOnGround);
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
