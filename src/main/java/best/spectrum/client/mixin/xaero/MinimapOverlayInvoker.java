/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.mixin.xaero;

import best.spectrum.client.compat.HudHook;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;
import xaero.common.settings.ModSettings;
import xaero.lib.client.config.ClientConfigManager;
import xaero.lib.client.graphics.XaeroBufferProvider;

@Pseudo
@Mixin(targets = "xaero.common.minimap.render.MinimapRenderer", remap = false)
public interface MinimapOverlayInvoker extends HudHook {
    @Invoker("renderCompass")
    void spectrum$compass(PoseStack pose, ModSettings settings, ClientConfigManager config, XaeroBufferProvider buffers, int halfWidth, int halfHeight, int radius, double sin, double cos, boolean round, float scale);

    @Invoker("drawArrow")
    void spectrum$arrow(PoseStack pose, float angle, double dx, double dy, float red, float green, float blue, float alpha, PreparedRenderType.Texture texture, ClientConfigManager config);
}
