/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.IncomingVelocityEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.SettingGroup;
import net.minecraft.world.phys.Vec3;

public final class Velocity extends Module {

    private enum Mode {
        VANILLA
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Knockback adjustment method")
            .defaultValue(Mode.VANILLA)
            .build();
    private final BooleanSetting knockback = BooleanSetting.builder("knockback")
            .description("Custom knockback multipliers")
            .defaultValue(true)
            .build();
    private final FloatSetting horizontal = FloatSetting.builder("H")
            .displayName("Horizontal")
            .description("Horizontal knockback multiplier")
            .defaultValue(0F)
            .bounds(0F, 1F)
            .precision(2)
            .build();
    private final FloatSetting vertical = FloatSetting.builder("V")
            .displayName("Vertical")
            .description("Vertical knockback multiplier")
            .defaultValue(0F)
            .bounds(0F, 1F)
            .precision(2)
            .build();

    public Velocity() {
        super("Velocity", "Modify incoming knockback");
        addSettings(mode, knockback);
        addGroup(SettingGroup.builder("knockback")
                .visibleWhen(knockback::get)
                .add(horizontal)
                .add(vertical)
                .build());
    }

    @Subscribe
    private void onIncomingVelocity(IncomingVelocityEvent event) {
        if (!knockback.get()) {
            return;
        }
        switch (mode.get()) {
            case VANILLA -> {
                Vec3 velocity = event.velocity();
                event.setVelocity(new Vec3(velocity.x * horizontal.get(), velocity.y * vertical.get(),
                        velocity.z * horizontal.get()));
            }
        }
    }
}
