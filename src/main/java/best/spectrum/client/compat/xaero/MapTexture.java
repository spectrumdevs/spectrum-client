/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.compat.xaero;

import best.spectrum.client.util.render.GuiCanvas;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;
import xaero.hud.minimap.render.MinimapPipRenderState;

/** Receives Xaero's final blit. The texture and its lifetime still belong to Xaero. */
final class MapTexture extends GuiRenderState {
    private TextureSetup texture;

    @Override
    public void addBlitToCurrentLayer(BlitRenderState blit) {
        texture = blit.textureSetup();
    }

    void clear() {
        texture = null;
    }

    void draw(GuiCanvas canvas, MinimapPipRenderState map, float x, float y, float units) {
        final Matrix3x2f pose = new Matrix3x2f(canvas.graphics().pose()).translate(x, y).scale(units);
        final int dx = map.getScaledHorizontalPadding();
        final int dy = map.getScaledVerticalPadding();
        final int alpha = canvas.faded(0xffffffff) >>> 24;
        final BlitRenderState quad = new BlitRenderState(GuiPipeline.TEXTURED_PREMULTIPLIED_ALPHA,
                TextureSetup.noTexture(), pose, -dx, -dy, map.getBoxSize() + dx, map.getBoxSize() + dy,
                0, 1, 1, 0, alpha * 0x01010101, canvas.graphics().scissorStack.peek());
        canvas.graphics().guiRenderState.addGuiElement(new Tile(quad, this));
    }

    // Gameplay layout runs before PiP preparation. Both GUI renderers resolve textures after that step.
    private record Tile(BlitRenderState quad, MapTexture map) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return quad.pipeline();
        }

        @Override
        public TextureSetup textureSetup() {
            return map.texture == null ? TextureSetup.noTexture() : map.texture;
        }

        @Override
        public ScreenRectangle scissorArea() {
            return quad.scissorArea();
        }

        @Override
        public ScreenRectangle bounds() {
            return quad.bounds();
        }

        @Override
        public void buildVertices(VertexConsumer output) {
            if (map.texture != null) {
                quad.buildVertices(output);
            }
        }
    }
}
