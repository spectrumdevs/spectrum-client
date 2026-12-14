/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules;

import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.movement.modules.Flight;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.SettingGroup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

public final class ViewBobbing extends Module {
    private enum When {
        FLIGHT,
        ALWAYS
    }

    private final EnumSetting<When> when = EnumSetting.builder("when", When.class)
            .description("When to apply view bobbing")
            .defaultValue(When.FLIGHT)
            .build();
    private final FloatSetting strength = FloatSetting.builder("strength")
            .description("View bobbing strength")
            .defaultValue(1F)
            .bounds(0F, 2F)
            .precision(2)
            .build();
    private final BooleanSetting worldBobbing = BooleanSetting.builder("world-bobbing")
            .description("Apply bobbing to the world as well as the hands")
            .defaultValue(true)
            .build();

    private LocalPlayer trackedPlayer;
    private float previousBob;
    private float bob;
    private float previousWalkDistance;
    private float walkDistance;

    public ViewBobbing() {
        super("ViewBobbing", "Apply view bobbing while moving");
        addGroup(SettingGroup.builder("general")
                .add(when)
                .add(strength)
                .add(worldBobbing)
                .build());
    }

    @Subscribe
    private void onTick(TickEvent.Post event) {
        final LocalPlayer player = event.minecraft().player;
        if (player != trackedPlayer) {
            reset();
            trackedPlayer = player;
        }
        if (player == null) {
            return;
        }

        final double horizontalDistance = Math.hypot(player.getX() - player.xo, player.getZ() - player.zo);
        // Vanilla's walking distance does not advance for every kind of movement, such as riding.
        previousWalkDistance = walkDistance;
        walkDistance += (float) horizontalDistance * 0.6F;
        if (horizontalDistance < 1.0E-6D) {
            previousBob = 0F;
            bob = 0F;
            return;
        }
        previousBob = bob;
        final float targetBob = (float) Math.min(horizontalDistance, 0.1D);
        bob += (targetBob - bob) * 0.4F;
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
        trackedPlayer = null;
        previousBob = 0F;
        bob = 0F;
        previousWalkDistance = 0F;
        walkDistance = 0F;
    }

    public boolean applies(Minecraft minecraft) {
        return isEnabled() && minecraft.player != null && minecraft.getCameraEntity() == minecraft.player
                && (when.get() == When.ALWAYS
                || ModuleManager.getInstance().find(Flight.class).orElseThrow().isEnabled());
    }

    public boolean worldBobbing() {
        return worldBobbing.get();
    }

    public float bob(float partialTick) {
        return Mth.lerp(partialTick, previousBob, bob) * strength.get();
    }

    public float walkDistance(float partialTick) {
        return -(walkDistance + (walkDistance - previousWalkDistance) * partialTick);
    }
}
