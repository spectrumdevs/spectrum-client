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

@Pseudo
@Mixin(targets = "xaero.common.minimap.render.MinimapRendererHelper", remap = false)
public interface MinimapFrameInvoker extends HudHook {
    @Invoker("drawTexturedElipseInsideRectangleFrame")
    void spectrum$frameArc(PoseStack pose, boolean vertical, boolean mirror, double angle, int from, int to, int segments, float thickness, float x, float y, int u, int v, float diameter, float width, float height, int cap, float textureSize, PreparedRenderType.Texture texture);
}
