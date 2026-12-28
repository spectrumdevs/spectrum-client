/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.placement;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public final class PlacementCollisionTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            context.runOnClient(client -> {
                final LocalPlayer player = client.player;
                final Vec3 start = player.position();
                final BlockPos target = player.blockPosition().east();
                final Vec3 center = Vec3.atBottomCenterOf(target);
                final RemotePlayer other = new RemotePlayer(client.level, new GameProfile(UUID.randomUUID(), "Other"));
                other.setId(-1);
                // A standing player extends 0.3 blocks from their center. Cross the edge by just 0.01.
                other.snapTo(center.add(0.79, 0, 0));
                client.level.addEntity(other);
                try {
                    expect(player, target, Items.WOOL.white(), null, "Remote player clips the east face");
                    other.setPos(center.add(0.81, 0, 0));
                    expect(player, target, Items.WOOL.white(), Blocks.WOOL.white().defaultBlockState(),
                            "Remote player cleared the east face");

                    player.setPos(center.add(-0.79, 0, 0));
                    expect(player, target, Items.WOOL.white(), null, "Local player clips the west face");
                    player.setPos(start);

                    other.setPos(center.add(0, 0.5, 0));
                    expect(player, target, Items.WOOL.white(), null, "Remote player occupies the upper half");
                    expect(player, target, Items.STONE_SLAB, Blocks.STONE_SLAB.defaultBlockState(),
                            "A bottom slab fits exactly beneath the remote player");
                    other.setPos(center.add(0, 0.49, 0));
                    expect(player, target, Items.STONE_SLAB, null, "Remote player clips the slab surface");
                } finally {
                    player.setPos(start);
                    other.discard();
                }
            });
        }
    }

    private static void expect(LocalPlayer player, BlockPos target, Item item, @Nullable BlockState expected,
                               String scenario) {
        final BlockHitResult hit = new BlockHitResult(Vec3.atBottomCenterOf(target), Direction.UP,
                target.below(), false);
        final BlockState actual = PlacementManager.placementState(player, target, InteractionHand.MAIN_HAND,
                new ItemStack(item), hit);
        if (actual != expected) {
            throw new AssertionError(scenario + ", expected " + expected + " but got " + actual);
        }
    }
}
