/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules.esp;

import best.spectrum.client.command.CommandManager;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.event.InGameOverlayRenderEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.module.setting.Setting;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ESPTest implements FabricClientGameTest {
    private final Map<EntityType<?>, Integer> outlines = new HashMap<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            context.waitFor(client -> client.player.onGround());
            final ESP esp = context.computeOnClient(client -> ModuleManager.getInstance().find(ESP.class).orElseThrow());
            final RegistryMultiSelectSetting<?> types = (RegistryMultiSelectSetting<?>) esp.groups().stream()
                    .flatMap(group -> group.settings().stream()).filter(setting -> setting.id().equals("entities"))
                    .findFirst().orElseThrow();
            if (types.registry() != BuiltInRegistries.ENTITY_TYPE || types.choices().size() != types.registry().size()
                    || !types.get().equals(Set.of(EntityTypes.PLAYER, EntityTypes.ITEM))) {
                throw new AssertionError("ESP should offer all entity types and default to players and items");
            }

            context.runOnClient(client -> {
                spawnTargets(client);
                EventManager.getInstance().register(this);
                ModuleManager.getInstance().setEnabled(esp, true);
            });
            try {
                context.waitTicks(5);
                context.takeScreenshot("esp-2d");
                context.runOnClient(client -> {
                    set(client, "mode box");
                    set(client, "color #FF40CAFF");
                    set(client, "entities player,item,pig");
                });
                context.waitTicks(3);
                context.takeScreenshot("esp-box");
                context.runOnClient(client -> {
                    set(client, "mode glow");
                    set(client, "color #FFBB11FF");
                    set(client, "entities player,pig");
                });
                context.waitFor(client -> outlines.equals(Map.of(EntityTypes.PLAYER, 0xffffbb11, EntityTypes.PIG, 0xffffbb11)));
                context.takeScreenshot("esp-glow");
                context.runOnClient(client -> set(client, "entities item"));
                context.waitFor(client -> outlines.equals(Map.of(EntityTypes.ITEM, 0xffffbb11)));
                context.runOnClient(client -> set(client, "entities []"));
                context.waitFor(client -> outlines.isEmpty());
            } finally {
                context.runOnClient(client -> {
                    EventManager.getInstance().unregister(this);
                    ModuleManager.getInstance().setEnabled(esp, false);
                    esp.groups().forEach(group -> group.settings().forEach(Setting::reset));
                });
            }
        }
    }

    private static void spawnTargets(Minecraft client) {
        final Vec3 origin = client.player.position();
        client.player.setYRot(0);
        client.player.setXRot(10);
        final RemotePlayer player = new RemotePlayer(client.level, new GameProfile(UUID.randomUUID(), "Other"));
        player.setId(-1);
        player.snapTo(origin.add(2, 0, 4), 180, 0);
        player.setYHeadRot(180);
        player.setYBodyRot(180);
        client.level.addEntity(player);
        final ItemEntity item = new ItemEntity(client.level, origin.x + 0.6, origin.y, origin.z + 3.2,
                new ItemStack(Items.DIAMOND), 0, 0, 0);
        item.setId(-2);
        client.level.addEntity(item);
        final Pig pig = new Pig(EntityTypes.PIG, client.level);
        pig.setId(-3);
        pig.snapTo(origin.add(-2.2, 0, 4.5));
        client.level.addEntity(pig);
    }

    private static void set(Minecraft client, String command) {
        CommandManager.execute(".set esp " + command, client.getConnection().getSuggestionsProvider());
        client.gui.hud.getChat().clearMessages(false);
    }

    @Subscribe
    private void captureOutlines(InGameOverlayRenderEvent event) {
        if (event.layer() != InGameOverlayRenderEvent.Layer.BEHIND_SCREEN) return;
        outlines.clear();
        final Minecraft client = Minecraft.getInstance();
        for (final EntityRenderState state : client.gameRenderer.gameRenderState().levelRenderState.entityRenderStates) {
            if (state.appearsGlowing()) {
                outlines.put(state.entityType, state.outlineColor);
            }
        }
    }
}
