/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.ui.alt.AltManagerScreen;
import best.spectrum.client.ui.alt.TitlePlayer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TitleScreen.class)
abstract class TitleScreenMixin extends Screen {
    @Unique private TitlePlayer spectrum$player;
    @Unique private Button spectrum$accounts;
    @Unique private Button spectrum$singleplayer;
    @Unique private Button spectrum$options;

    protected TitleScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void spectrum$addAccounts(CallbackInfo callback) {
        final Component singleplayer = Component.translatable("menu.singleplayer");
        final Component options = Component.translatable("menu.options");
        for (final GuiEventListener child : children()) {
            if (!(child instanceof Button button)) continue;
            if (button.getMessage().equals(singleplayer)) {
                spectrum$singleplayer = button;
            } else if (button.getMessage().equals(options)) {
                spectrum$options = button;
            }
        }
        spectrum$player = new TitlePlayer(minecraft);
        spectrum$accounts = addRenderableWidget(Button.builder(Component.literal("Accounts"),
                        button -> minecraft.gui.setScreen(new AltManagerScreen()))
                .size(98, 20).build());
        spectrum$positionAccounts();
    }

    @Unique
    private void spectrum$positionAccounts() {
        final int optionsLeft = spectrum$options == null ? width / 2 - 100 : spectrum$options.getX();
        final int left = spectrum$singleplayer == null ? optionsLeft : Math.min(optionsLeft, spectrum$singleplayer.getX());
        final int y = spectrum$options == null ? height / 4 + 144 : spectrum$options.getY();
        final int size = Math.min(left - 8, spectrum$options == null ? 98 : spectrum$options.getWidth());
        spectrum$accounts.setWidth(size);
        spectrum$accounts.setPosition((left - size) / 2, y);
    }

    @Inject(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void spectrum$drawPlayer(GuiGraphicsExtractor graphics, CallbackInfo callback) {
        if (spectrum$accounts == null || spectrum$accounts.getAlpha() <= 0) return;
        // Other menu mods can move the vanilla controls after init.
        spectrum$positionAccounts();
        final int top = spectrum$singleplayer == null ? height / 4 + 48 : spectrum$singleplayer.getY();
        final int center = spectrum$accounts.getX() + spectrum$accounts.getWidth() / 2;
        spectrum$player.extract(graphics, center, top, spectrum$accounts.getWidth(), spectrum$accounts.getAlpha());
    }
}
