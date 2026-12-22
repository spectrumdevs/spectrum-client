/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.BlockItem;

public final class Safewalk extends Module {
    private enum Mode {
        VANILLA,
        EAGLE
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Vanilla stops at ledges. Eagle also crouches at the edge.")
            .defaultValue(Mode.VANILLA)
            .build();
    private final BooleanSetting checkPitch = BooleanSetting.builder("check-pitch")
            .description("Only protect you while looking down")
            .build();
    private final IntSetting minPitch = IntSetting.builder("min-pitch")
            .description("Minimum angle below the horizon in degrees")
            .defaultValue(60)
            .bounds(0, 90)
            .visibleWhen(checkPitch::get)
            .build();
    private final BooleanSetting blocksOnly = BooleanSetting.builder("blocks-only")
            .description("Only protect you while holding a block in either hand")
            .build();
    private final BooleanSetting sneakOnly = BooleanSetting.builder("sneak-only")
            .description("Hold sneak to activate Safewalk. Only Eagle crouches at ledges.")
            .build();

    public Safewalk() {
        super("Safewalk", "Prevent walking off ledges");
        addSettings(mode, checkPitch, minPitch, blocksOnly, sneakOnly);
    }

    public boolean shouldProtect(LocalPlayer player) {
        if (checkPitch.get() && player.getXRot() < minPitch.get()) return false;
        if (blocksOnly.get() && !player.isHolding(stack -> stack.getItem() instanceof BlockItem)) return false;

        // The movement snapshot may already have consumed sneak as the trigger.
        return !sneakOnly.get() || Minecraft.getInstance().options.keyShift.isDown();
    }

    public static Input movementInput(ClientInput source, Input input) {
        final Safewalk safewalk = ModuleManager.getInstance().active(Safewalk.class).orElse(null);
        if (safewalk == null || !safewalk.sneakOnly.get()) return input;

        final LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || player.input != source || player.isPassenger() || player.getAbilities().flying
                || player.isSwimming() || !safewalk.shouldProtect(player)) return input;
        return withShift(input, false);
    }

    public void onEdge(ClientInput controls) {
        final Input input = controls.keyPresses;
        if (mode.get() != Mode.EAGLE || input.shift()) return;

        // KeyboardInput rebuilds this snapshot next tick, so new support releases sneak without touching the key.
        controls.keyPresses = withShift(input, true);
    }

    private static Input withShift(Input input, boolean shift) {
        return new Input(input.forward(), input.backward(), input.left(), input.right(),
                input.jump(), shift, input.sprint());
    }
}
