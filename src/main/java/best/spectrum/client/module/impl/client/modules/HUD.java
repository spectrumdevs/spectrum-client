/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.client.modules;

import best.spectrum.client.compat.HudIntegrations;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.event.FrameStartEvent;
import best.spectrum.client.event.HudRenderEvent;
import best.spectrum.client.event.InGameOverlayRenderEvent;
import best.spectrum.client.event.ServerTimeEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.ui.clickgui.screen.ClickGuiScreen;
import best.spectrum.client.ui.hud.HudLayout;
import best.spectrum.client.ui.hud.HudWidget;
import best.spectrum.client.ui.hud.LogoWidget;
import best.spectrum.client.ui.hud.ModuleListWidget;
import best.spectrum.client.ui.hud.RearViewWidget;
import best.spectrum.client.util.ServerTickRate;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.PlayerRenderer;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.achievement.StatsScreen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class HUD extends Module {
    private enum HideIn {
        F1, F3, CHAT, INVENTORY, CONTAINERS, CLICK_GUI, PAUSE_MENU, OPTIONS, DEATH,
        PLAYER_LIST_KEY, ADVANCEMENTS, STATISTICS, SOCIAL_INTERACTIONS, LOADING, OVERLAYS, OTHER_SCREENS;

        @Override
        public String toString() {
            return switch (this) {
                case F1 -> "F1 (Hide GUI)";
                case F3 -> "F3 (Debug)";
                case CLICK_GUI -> "ClickGUI";
                default -> name();
            };
        }
    }

    private final DoubleSetting scale = DoubleSetting.builder("scale")
            .defaultValue(100D).bounds(50D, 200D).step(1D).unit("%")
            .description("Size of all HUD widgets")
            .build();
    private final IntSetting margin = IntSetting.builder("margin")
            .defaultValue(16).bounds(0, 64).step(1)
            .description("Space between tiled widgets and screen edges")
            .build();
    private final IntSetting padding = IntSetting.builder("padding")
            .defaultValue(5).bounds(0, 64).step(1)
            .description("Space between tiled widgets")
            .build();
    private final BooleanSetting aboveHotbar = BooleanSetting.builder("above-hotbar")
            .defaultValue(true).description("Bottom-center widgets above the hotbar and status bars").build();
    private final EnumMultiSelectSetting<HideIn> hideIn = EnumMultiSelectSetting.builder("hide-in", HideIn.class)
            .defaultValue(Set.of(HideIn.F1, HideIn.F3, HideIn.PAUSE_MENU, HideIn.OPTIONS, HideIn.LOADING, HideIn.OVERLAYS, HideIn.OTHER_SCREENS))
            .description("Screens and conditions that hide the HUD")
            .build();
    private final ServerTickRate tickRate = new ServerTickRate();
    private final PlayerRenderer player = new PlayerRenderer();
    private final RearViewWidget rearView = new RearViewWidget();
    private final HudLayout layout;
    private Rectangle playerList;

    public HUD() {
        super("HUD", "Show HUD widgets in game", true);
        final List<HudWidget> widgets = new ArrayList<>();
        widgets.add(HudWidget.builder("logo", "Logo").size(66, 66).draw(new LogoWidget()));
        HudIntegrations.register(widgets);
        widgets.add(new ModuleListWidget().widget());
        widgets.add(HudWidget.builder("fps", "FPS").text("FPS", () -> Integer.toString(Minecraft.getInstance().getFps())));
        widgets.add(HudWidget.builder("tps", "TPS").text("TPS", this::tps));
        widgets.add(HudWidget.builder("player", "Player").size(110, 144).draw((canvas, x, y, width, height) ->
                player.draw(canvas.graphics(), x, y, x + width, y + height)));
        widgets.add(HudWidget.builder("coordinates", "Coordinates").at(HudLayout.Region.BOTTOM_RIGHT)
                .text("XYZ", HUD::coordinates));
        widgets.add(rearView.widget());
        layout = new HudLayout(widgets);

        addSettings(scale, margin, padding, aboveHotbar, hideIn);
    }

    public HudLayout layout() {
        return layout;
    }

    public GuiViewport viewport(Window window) {
        return GuiViewport.of(window, scale.get());
    }

    public void includePlayerList(int left, int top, int right, int bottom) {
        final int pixels = Minecraft.getInstance().getWindow().getGuiScale();
        if (playerList == null) {
            playerList = new Rectangle(left * pixels, top * pixels, (right - left) * pixels, (bottom - top) * pixels);
        } else {
            playerList.add(left * pixels, top * pixels);
            playerList.add(right * pixels, bottom * pixels);
        }
    }

    public void draw(GuiCanvas canvas, boolean preview, float opacity, HudWidget dragged) {
        layout.draw(canvas, preview, ConfigManager.getInstance().clickGuiSettings().animationsEnabled(),
                opacity, dragged, margin.get(), padding.get(), hotbarHeight(canvas), preview ? null : playerList);
    }

    public int bossBarOffset() {
        final Minecraft client = Minecraft.getInstance();
        if (isHidden(client)) return 0;

        final Window window = client.getWindow();
        final int switcher = (int) Math.ceil(ClickGuiController.switcherHeightPixels() / window.getGuiScale());
        final float inset = layout.topCenterInset();
        if (inset == 0) return switcher;

        // The first vanilla label starts three GUI units below the top edge.
        return Math.max(switcher, (int) Math.ceil(inset * viewport(window).pixelScale() / window.getGuiScale()) - 3);
    }

    private float hotbarHeight(GuiCanvas canvas) {
        final Minecraft client = Minecraft.getInstance();
        if (!aboveHotbar.get() || client.gameMode == null || client.gui.hud.isHidden()) return 0;
        int height = 23; // Top of the selected slot.
        if (client.gameMode.canHurtPlayer() && client.getCameraEntity() instanceof Player camera) {
            // Match Hud.extractPlayerHealth, including the previous health shown while hearts flash.
            final int shown = Math.max(client.gui.hud.displayHealth, Mth.ceil(camera.getHealth()));
            final float health = Math.max(camera.getMaxHealth(), shown);
            final int rows = Mth.ceil((health + Mth.ceil(camera.getAbsorptionAmount())) / 20F);
            final int rowSpacing = Math.max(12 - rows, 3);
            height = 49 + (rows - 1) * rowSpacing;
        }
        return height * client.getWindow().getGuiScale() * canvas.pixel();
    }

    public void draw(GuiGraphicsExtractor graphics, int guiScale) {
        final Window window = Minecraft.getInstance().getWindow();
        graphics.pose().pushMatrix().identity();
        try {
            draw(GuiCanvas.hud(graphics, viewport(window), guiScale), false, 1, null);
        } finally {
            graphics.pose().popMatrix();
        }
    }

    @Subscribe
    private void onFrameStart(FrameStartEvent event) {
        playerList = null;
        final Minecraft client = event.client();
        if (client.level == null || !rearView.widget().placement().visible() || isHidden(client)) return;
        if (hideIn.get().contains(HideIn.F1) && client.gui.hud.isHidden()) return;

        rearView.request(viewport(client.getWindow()));
    }

    @Subscribe
    private void onRender(HudRenderEvent event) {
        if (hideIn.get().contains(HideIn.F1)) {
            render(event.graphics());
        }
    }

    @Subscribe
    private void onOverlayRender(InGameOverlayRenderEvent event) {
        if (event.layer() == InGameOverlayRenderEvent.Layer.ABOVE_SCREEN && !hideIn.get().contains(HideIn.F1)) {
            render(event.graphics());
        }
    }

    private void render(GuiGraphicsExtractor graphics) {
        final Minecraft client = Minecraft.getInstance();
        if (isHidden(client)) return;
        // Native picture-in-picture textures must be prepared by Minecraft, even when ClickGUI draws the HUD.
        HudIntegrations.extract(graphics);
        if (ClickGuiController.deferHud()) return;

        draw(graphics, client.getWindow().getGuiScale());
    }

    private boolean isHidden(Minecraft client) {
        final Set<HideIn> selected = hideIn.get();
        // The F3 toggle is independent of debug entries pinned during normal gameplay.
        if (selected.contains(HideIn.F3) && client.debugEntries.isOverlayVisible()) return true;
        if (selected.contains(HideIn.PLAYER_LIST_KEY) && client.options.keyPlayerList.isDown()) return true;
        if (selected.contains(HideIn.CLICK_GUI) && ClickGuiController.isActive()) return true;
        if (selected.contains(HideIn.OVERLAYS) && client.gui.overlay() != null) return true;

        final Screen screen = client.gui.screen();
        if (screen == null || screen instanceof ClickGuiScreen) return false;
        return selected.contains(switch (screen) {
            case ChatScreen ignored -> HideIn.CHAT;
            case InventoryScreen ignored -> HideIn.INVENTORY;
            case CreativeModeInventoryScreen ignored -> HideIn.INVENTORY;
            case AbstractContainerScreen<?> ignored -> HideIn.CONTAINERS;
            case PauseScreen ignored -> HideIn.PAUSE_MENU;
            case OptionsScreen ignored -> HideIn.OPTIONS;
            case OptionsSubScreen ignored -> HideIn.OPTIONS;
            case DeathScreen ignored -> HideIn.DEATH;
            case AdvancementsScreen ignored -> HideIn.ADVANCEMENTS;
            case StatsScreen ignored -> HideIn.STATISTICS;
            case SocialInteractionsScreen ignored -> HideIn.SOCIAL_INTERACTIONS;
            case LevelLoadingScreen ignored -> HideIn.LOADING;
            case ProgressScreen ignored -> HideIn.LOADING;
            default -> HideIn.OTHER_SCREENS;
        });
    }

    @Subscribe
    private void onServerTime(ServerTimeEvent event) {
        final ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            tickRate.sample(event.gameTime(), System.nanoTime(), level.tickRateManager().tickrate());
        }
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        tickRate.reset();
    }

    @Override
    protected void onDisable() {
        tickRate.reset();
    }

    private String tps() {
        final ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return "20.0";
        return level.tickRateManager().isFrozen() ? "0.0" : tickRate.display();
    }

    private static String coordinates() {
        final LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? "128, 64, -256" : player.blockPosition().toShortString();
    }
}
