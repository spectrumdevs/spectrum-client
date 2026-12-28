/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.BlockInteractionEvent.Action;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.mining.MiningTools;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.function.BooleanSupplier;

public final class AutoTool extends Module {
    private final MiningTools tools = new MiningTools();
    private final EnumSetting<Mode> swap = HotbarManager.swapSetting(Mode.SILENT, this::release);
    private final IntSetting tickDelay = IntSetting.builder("tick-delay")
            .description("Ticks between switching tools and mining")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .visibleWhen(() -> swap.get() != Mode.NONE)
            .build();

    public AutoTool() {
        super("AutoTool", "Select the best tool for the block you mine");
        addSettings(swap, tickDelay);
    }

    public boolean mine(Minecraft minecraft, Action action, BooleanSupplier attack) {
        if (swap.get() == Mode.NONE) return attack.getAsBoolean();
        final LocalPlayer player = minecraft.player;
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || player.isSpectator()
                || player.getAbilities().instabuild) {
            release();
            return attack.getAsBoolean();
        }

        final BlockPos pos = hit.getBlockPos();
        final BlockState state = minecraft.level.getBlockState(pos);
        if (hit.getType() == HitResult.Type.MISS || state.isAir()) {
            // Stop the old break without re-equipping the sword between targets.
            if (hasTool() && minecraft.gameMode.isDestroying()) {
                minecraft.gameMode.stopDestroyBlock();
            }
            return attack.getAsBoolean();
        }
        if (state.getDestroySpeed(minecraft.level, pos) < 0) {
            release();
            return attack.getAsBoolean();
        }

        return tools.mine(this, minecraft, pos, action, swap.get(), tickDelay.get(), attack);
    }

    public boolean hasTool() {
        return tools.hasTool();
    }

    public boolean keepTool(Minecraft minecraft) {
        tools.beginTick(minecraft);
        if (!hasTool()) return false;
        // Swapping hands bypasses vanilla's usual slot sync before an interaction.
        if (!minecraft.options.keyAttack.isDown() || minecraft.gui.screen() != null || minecraft.player.isUsingItem()
                || !tools.holdsSlot(minecraft.player.getInventory())
                || minecraft.hitResult == null || minecraft.hitResult.getType() == HitResult.Type.ENTITY
                || ((KeyMappingAccessor) minecraft.options.keyDrop).spectrum$pendingClicks() > 0
                || ((KeyMappingAccessor) minecraft.options.keySwapOffhand).spectrum$pendingClicks() > 0) {
            release();
            return false;
        }
        return swap.get() == Mode.SILENT;
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        tools.release();
    }

    @Override
    protected void onDisable() {
        release();
    }

    private void release() {
        if (!hasTool()) return;
        tools.release();

        // With a spear back in hand, vanilla returns before stopping the previous break.
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameMode != null && minecraft.gameMode.isDestroying() && minecraft.player != null
                && minecraft.player.getMainHandItem().has(DataComponents.PIERCING_WEAPON)) {
            minecraft.gameMode.stopDestroyBlock();
        }
    }
}
