/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.IntSetting;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

public final class FastPlace extends Module {
    private final IntSetting tickDelay = IntSetting.builder("tick-delay")
            .description("Idle ticks between uses. Zero allows one use per tick.")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .build();
    private final BooleanSetting blocksOnly = BooleanSetting.builder("blocks-only")
            .displayName("Blocks only")
            .description("Only change use speed while holding a block in either hand")
            .defaultValue(true)
            .build();

    private long nextUseTick;

    public FastPlace() {
        super("FastPlace", "Control the delay between block placements and other uses");
        addSettings(tickDelay, blocksOnly);
    }

    public boolean appliesTo(ItemStack mainHand, ItemStack offhand) {
        return !blocksOnly.get() || mainHand.getItem() instanceof BlockItem || offhand.getItem() instanceof BlockItem;
    }

    public boolean ready(long tick) {
        return tick >= nextUseTick;
    }

    public boolean tryUse(long tick) {
        if (!ready(tick)) return false;
        nextUseTick = tick + tickDelay.get() + 1;
        return true;
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        nextUseTick = 0;
    }

    @Override
    protected void onDisable() {
        nextUseTick = 0;
    }
}
