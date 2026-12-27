/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.event.AttackEvent;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.EntityHitResult;

public final class AuraReachTest implements FabricClientGameTest {
    private Aura aura;
    private Entity target;
    private boolean manualClick;
    private int attacks;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final int id = world.getServer().computeOnServer(server -> {
                final ServerPlayer player = world.getConnection().getServerPlayer();
                final ItemStack sword = new ItemStack(Items.IRON_SWORD);
                sword.set(DataComponents.ATTACK_RANGE, new AttackRange(0, 2, 0, 2, 0, 1));
                player.setItemInHand(InteractionHand.MAIN_HAND, sword);

                // The near face of the husk is 4.7 blocks from the player's eyes.
                final Husk husk = new Husk(EntityTypes.HUSK, player.level());
                husk.setNoAi(true);
                husk.setPermanentlyInvulnerable(true);
                husk.snapTo(player.position().add(0, 0, 5));
                player.level().addFreshEntity(husk);
                return husk.getId();
            });
            context.waitFor(client -> client.level.getEntity(id) != null
                    && client.player.getMainHandItem().has(DataComponents.ATTACK_RANGE));
            context.runOnClient(client -> {
                target = client.level.getEntity(id);
                aura = ModuleManager.getInstance().find(Aura.class).orElseThrow();
                ((DoubleSetting) setting("aim-range")).set(6D);
                EventManager.getInstance().register(this);
                ModuleManager.getInstance().setEnabled(aura, true);
            });
            try {
                checkAttack(context, 4.69, 5, false);
                context.runOnClient(client -> manualClick = true);
                context.waitTick();
                context.runOnClient(client -> {
                    if (!Aura.isTargeting() || !client.player.isSwinging() || attacks != 0) {
                        throw new AssertionError("A manual click while Aura aims must swing without attacking");
                    }
                });
                checkAttack(context, 4.7, 0, true);

                final BlockPos wall = context.computeOnClient(client -> client.player.blockPosition().offset(0, 0, 2));
                world.getServer().runOnServer(server -> {
                    server.overworld().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
                    server.overworld().setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
                });
                context.waitFor(client -> client.level.getBlockState(wall.above()).is(Blocks.STONE));
                checkAttack(context, 5, 0, false);
                checkAttack(context, 5, 4.69, false);
                checkAttack(context, 1, 4.7, true);
            } finally {
                context.runOnClient(client -> {
                    ModuleManager.getInstance().setEnabled(aura, false);
                    EventManager.getInstance().unregister(this);
                });
            }
        }
    }

    private Setting<?> setting(String id) {
        return aura.groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }

    private void checkAttack(ClientGameTestContext context, double attack, double walls, boolean expected) {
        context.runOnClient(client -> {
            attacks = 0;
            ((DoubleSetting) setting("attack-range")).set(attack);
            ((BooleanSetting) setting("walls")).set(walls > 0);
            if (walls > 0) {
                ((DoubleSetting) setting("wall-range")).set(walls);
            }
        });
        context.waitTicks(20); // Allow a full sword cooldown between hits.
        context.runOnClient(client -> {
            if ((attacks > 0) != expected) {
                throw new AssertionError("Attack range " + attack + ", wall range " + walls + ", attacks " + attacks);
            }
        });
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void click(PostHotbarInputEvent event) {
        if (!manualClick) return;
        manualClick = false;
        // Supply a distant hit after picking so the real click reaches startAttack's range check.
        event.minecraft().hitResult = new EntityHitResult(target, target.getBoundingBox().getCenter());
        KeyMapping.click(event.minecraft().options.keyAttack.getDefaultKey());
    }

    @Subscribe
    private void attack(AttackEvent.Post event) {
        if (event.target() == target) {
            attacks++;
        }
    }
}
