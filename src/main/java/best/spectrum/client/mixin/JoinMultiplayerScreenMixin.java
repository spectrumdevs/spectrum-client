/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.config.ProxyManager;
import best.spectrum.client.ui.proxy.ProxyManagerScreen;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JoinMultiplayerScreen.class)
abstract class JoinMultiplayerScreenMixin extends Screen {
    @Unique private Button spectrum$proxy;

    protected JoinMultiplayerScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void spectrum$addProxyButton(CallbackInfo callback) {
        spectrum$proxy = addRenderableWidget(Button.builder(Component.literal("Proxies"),
                button -> minecraft.gui.setScreen(new ProxyManagerScreen(this))).bounds(6, 6, 98, 20).build());
        spectrum$updateProxyButton();
    }

    @Inject(method = "repositionElements", at = @At("TAIL"))
    private void spectrum$returnFromProxyManager(CallbackInfo callback) {
        if (spectrum$proxy != null) {
            spectrum$updateProxyButton();
        }
    }

    @Unique
    private void spectrum$updateProxyButton() {
        final ProxyManager manager = ProxyManager.getInstance();
        final boolean enabled = !manager.unavailable() && manager.active() != null;
        final Component state = manager.unavailable() ? Component.literal("Error")
                : Component.translatable(enabled ? "options.on" : "options.off");
        spectrum$proxy.setMessage(Component.literal("Proxy: ").append(state)
                .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
        spectrum$proxy.setTooltip(Tooltip.create(Component.literal(enabled
                ? "Manage proxies. Active: " + manager.active().name() : "Manage proxies")));
    }
}
