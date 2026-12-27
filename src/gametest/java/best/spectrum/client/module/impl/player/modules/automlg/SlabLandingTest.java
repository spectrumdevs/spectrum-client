/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.automlg;

import best.spectrum.client.util.inventory.HotbarManager.Mode;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

public final class SlabLandingTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            context.runOnClient(client -> {
                final LocalPlayer player = client.player;
                final BlockPos floor = player.blockPosition().below();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));
                player.setPos(Vec3.atCenterOf(floor).add(0, 2.5, 0));
                player.setOnGround(false);
                player.setDeltaMovement(0, -1, 0);
                player.fallDistance = 5;

                final BlockState slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
                client.level.setBlockAndUpdate(floor, slab);
                if (Clutch.find(player, Set.of(AutoMLG.Type.WATER), 4, 4.6, false, Mode.NONE) != null) {
                    throw new AssertionError("A single slab would absorb the water");
                }

                client.level.setBlockAndUpdate(floor, slab.setValue(SlabBlock.TYPE, SlabType.DOUBLE));
                final Clutch plan = Clutch.find(player, Set.of(AutoMLG.Type.WATER), 4, 4.6, false, Mode.NONE);
                if (plan == null || !plan.target().equals(floor.above())) {
                    throw new AssertionError("AutoMLG should place water above a double slab");
                }
            });
        }
    }
}
