/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin;

import best.spectrum.client.config.ProxyManager;
import best.spectrum.client.proxy.ProxyRoute;
import io.netty.channel.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// The legacy retry bypasses Connection.connect. ViaFabricPlus replaces the caller entirely.
@Mixin(targets = "net.minecraft.client.multiplayer.ServerStatusPinger$2")
abstract class LegacyPingChannelMixin {
    @Inject(method = "initChannel", at = @At("TAIL"))
    private void spectrum$routeLegacyPing(Channel channel, CallbackInfo callback) {
        final ProxyRoute route = ProxyManager.getInstance().route();
        if (route != null) {
            channel.pipeline().addFirst(route.handler());
        }
    }
}
