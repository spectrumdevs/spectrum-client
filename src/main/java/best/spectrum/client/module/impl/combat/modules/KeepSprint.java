/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.event.AttackEvent;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;

public final class KeepSprint extends Module {
    private enum Mode {
        VANILLA,
        SWING
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("The KeepSprint mode to use")
            .defaultValue(Mode.VANILLA)
            .build();
    private final IntSetting slowdown = IntSetting.builder("slowdown")
            .description("Percentage of vanilla attack slowdown to keep")
            .defaultValue(0).bounds(0, 100).step(1).unit("%")
            .visibleWhen(() -> mode.get() == Mode.VANILLA)
            .build();

    public KeepSprint() {
        super("KeepSprint", "Reduce slowdown after attacking a target");
        addSettings(mode, slowdown);
    }

    public double slowdownFraction() {
        return switch (mode.get()) {
            case VANILLA -> slowdown.get() / 100D;
            case SWING -> 0D;
        };
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onAttack(AttackEvent.Pre event) {
        if (!(event.target() instanceof Player)) return;
        final LocalPlayer player = event.player();
        if (!shouldSwingBeforeAttack(player.isSprinting(), player.input.keyPresses)) return;

        player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        player.connection.send(ServerboundPunchPacket.INSTANCE);
    }

    boolean shouldSwingBeforeAttack(boolean sprinting, Input input) {
        return mode.get() == Mode.SWING && sprinting && input.forward() && !input.backward();
    }
}
