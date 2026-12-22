/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.xaero;

import best.spectrum.client.mixin.xaero.MinimapFrameInvoker;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.joml.Matrix4f;
import xaero.common.minimap.render.MinimapRendererHelper;
import xaero.hud.minimap.common.config.MinimapConfigConstants;
import xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions;
import xaero.hud.render.TextureLocations;
import xaero.lib.client.config.ClientConfigManager;
import xaero.lib.client.graphics.XaeroRenderType;
import xaero.lib.client.graphics.util.ImmediateRenderUtil;
import xaero.lib.client.graphics.util.TextureUtils;

/** Frame regions in Xaero's active minimap_frame.png, including resource-pack replacements. */
final class MapFrame {
    private MapFrame() {
    }

    static void draw(PoseStack pose, MinimapRendererHelper helper, ClientConfigManager config, int size, boolean round) {
        final int frame = config.getEffective(MinimapProfiledConfigOptions.FRAME);
        if (frame >= MinimapConfigConstants.FRAME_NAMES.length - 1) return;

        final PreparedRenderType.Texture texture = new PreparedRenderType.Texture("Sampler0",
                TextureUtils.getView(TextureLocations.MINIMAP_FRAME_TEXTURES),
                TextureUtils.getSampler(TextureLocations.MINIMAP_FRAME_TEXTURES));
        final int color = frame == 0 ? 0xffffff
                : MinimapConfigConstants.COLORS[config.getEffective(MinimapProfiledConfigOptions.FRAME_COLOR)];
        ImmediateRenderUtil.setShaderColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f,
                (color & 255) / 255f, 1);
        try {
            if (round) {
                circle(pose, (MinimapFrameInvoker) helper, texture, size, frame);
            } else {
                square(pose.last().pose(), helper, texture, size, frame);
            }
        } finally {
            ImmediateRenderUtil.setShaderColor(1, 1, 1, 1);
        }
    }

    private static void circle(PoseStack pose, MinimapFrameInvoker helper, PreparedRenderType.Texture texture,
                               int size, int frame) {
        final int v = 210 + frame * 4;
        final int segments = Math.max(32, 4 * (int) Math.ceil(Math.PI * (size + 8) / 32));
        final double angle = -Math.PI / 4 - 16.0 / (size / 2 + 4);
        final int start = (int) ((Math.PI / 4 - angle) * segments / (2 * Math.PI));
        final int middle = start + segments / 4;
        final int end = start + segments / 2;
        helper.spectrum$frameArc(pose, false, false, angle, 0, start, segments, 4, 0, 0,
                0, v, size, 73, 4, 32, 256, texture);
        helper.spectrum$frameArc(pose, true, false, angle, start, middle, segments, 4, 0, 0,
                138, v, size, 68, 4, 20, 256, texture);
        helper.spectrum$frameArc(pose, true, true, angle, middle, end, segments, 4, 0, 0,
                138, v, size, 68, 4, 20, 256, texture);
        helper.spectrum$frameArc(pose, false, false, angle, end, segments, segments, 4, 0, 0,
                0, v, size, 73, 4, 32, 256, texture);
    }

    private static void square(Matrix4f pose, MinimapRendererHelper helper, PreparedRenderType.Texture texture,
                               int size, int frame) {
        final BufferBuilder out = ImmediateRenderUtil.begin(PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_TEX);
        final int far = size - 12;
        final int corner = 192 + frame * 16;
        for (int i = 0; i < 4; i++) {
            helper.addTexturedRectToExistingBuffer(pose, out, (i & 1) == 0 ? -4 : far, i < 2 ? -4 : far,
                    corner, 97 + i * 16, 16, 16);
        }
        // The horizontal strips span 226 texels. The vertical strips alternate two 113-texel sections.
        for (int x = 12; x < far; x += 226) {
            final int width = Math.min(far - x, 226);
            helper.addTexturedRectToExistingBuffer(pose, out, x, -4, 0, frame * 32, width, 16);
            helper.addTexturedRectToExistingBuffer(pose, out, x, far, 0, frame * 32 + 16, width, 16);
        }
        for (int y = 12; y < far; y += 113) {
            final int height = Math.min(far - y, 113);
            final int u = frame * 64 + ((y - 12) / 113 % 2) * 32;
            helper.addTexturedRectToExistingBuffer(pose, out, -4, y, u, 97, 16, height);
            helper.addTexturedRectToExistingBuffer(pose, out, far, y, u + 16, 97, 16, height);
        }
        ImmediateRenderUtil.drawImmediateMeshData(out.buildOrThrow(), XaeroRenderType.RP_POSITION_TEX_NO_ALPHA, texture);
    }
}
