/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.client.modules;

import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.ui.hud.HudLayout;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.util.render.RearViewRenderer;
import com.mojang.blaze3d.platform.Window;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class HudHotbarTest implements FabricClientGameTest {
    private int worldPasses;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (final TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> world.getConnection().getServerPlayer()
                    .setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE)));
            context.waitFor(client -> client.player.getArmorValue() > 0);

            final HUD hud = context.computeOnClient(client -> ModuleManager.getInstance().active(HUD.class).orElseThrow());
            final HudWidget widget = hud.layout().widgets().stream()
                    .filter(tile -> tile.id().equals("rear-view")).findFirst().orElseThrow();
            final IntSetting margin = (IntSetting) hud.groups().stream().flatMap(group -> group.settings().stream())
                    .filter(setting -> setting.id().equals("margin")).findFirst().orElseThrow();
            final HudLayout.Placement original = widget.placement();
            context.runOnClient(client -> {
                LevelExtractionEvents.END_EXTRACTION.register(frame -> worldPasses = 0);
                LevelRenderEvents.START_MAIN.register(frame -> worldPasses++);
                margin.preview(0);
                widget.place(new HudLayout.Placement(true, HudLayout.Region.BOTTOM_CENTER, HudLayout.Flow.COLUMN, 0, 0));
            });
            try {
                awaitInset(context, hud, widget, 49);
                world.getServer().runOnServer(server -> world.getConnection().getServerPlayer()
                        .addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 600)));
                context.waitFor(client -> client.player.getAbsorptionAmount() > 0);
                awaitInset(context, hud, widget, 59);
                context.runOnClient(client -> {
                    if (RearViewRenderer.INSTANCE.texture() == null) {
                        throw new AssertionError("RearView should have a mirror texture");
                    }
                    if (worldPasses != 1) {
                        throw new AssertionError("Mods should see one world pass with RearView enabled, got " + worldPasses);
                    }
                    client.gui.hud.getChat().clearMessages(false);
                    client.gui.toastManager().clear();
                });
                context.waitTick();
                context.takeScreenshot("hud-extra-hearts");

                // Vanilla compresses the gap to nine units for three rows.
                world.getServer().runOnServer(server -> world.getConnection().getServerPlayer()
                        .addEffect(new MobEffectInstance(MobEffects.HEALTH_BOOST, 600, 4)));
                context.waitFor(client -> client.player.getMaxHealth() == 40);
                awaitInset(context, hud, widget, 67);
            } finally {
                context.runOnClient(client -> {
                    widget.place(original);
                    margin.clearPreview();
                });
            }
        }
    }

    private static void awaitInset(ClientGameTestContext context, HUD hud, HudWidget widget, int guiUnits) {
        context.waitFor(client -> {
            final Window window = client.getWindow();
            final float bottom = (widget.y() + widget.height()) * hud.viewport(window).pixelScale();
            return Math.abs(window.getHeight() - bottom - guiUnits * window.getGuiScale()) <= 1;
        });
    }
}
