/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import best.spectrum.client.util.render.font.FontRenderer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.variant.GuiRenderPipelineVariant;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix3x2fc;

import java.util.function.Supplier;

public final class GuiCanvas {
    private static final GuiPipeline BACKDROP = GuiPipeline.of(() -> RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("spectrum", "pipeline/click_gui_backdrop"))
            .withVertexShader(Identifier.fromNamespaceAndPath("spectrum", "core/click_gui_backdrop"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("spectrum", "core/click_gui_backdrop"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(GuiRenderPipelineVariant.DEFAULT.colorTargetState())
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .build());

    private final GuiGraphicsExtractor graphics;
    private final Renderer2d shapes;
    private final GuiViewport viewport;
    private final Supplier<TextureSetup> captureBackdrop;
    private final ScreenRectangle framebuffer;
    private final float unitsPerPixel;
    private TextureSetup backdropTexture;
    private float opacity = 1;

    GuiCanvas(GuiGraphicsExtractor graphics, GuiViewport viewport, Supplier<TextureSetup> captureBackdrop) {
        this(graphics, viewport, captureBackdrop, 1);
    }

    public static GuiCanvas hud(GuiGraphicsExtractor graphics, GuiViewport viewport, int guiScale) {
        return new GuiCanvas(graphics, viewport, TextureSetup::noTexture, 1f / guiScale);
    }

    private GuiCanvas(GuiGraphicsExtractor graphics, GuiViewport viewport, Supplier<TextureSetup> captureBackdrop,
                      float unitsPerPixel) {
        this.graphics = graphics;
        this.viewport = viewport;
        this.unitsPerPixel = unitsPerPixel;
        this.captureBackdrop = captureBackdrop;
        framebuffer = new ScreenRectangle(0, 0, graphics.guiWidth(), graphics.guiHeight());
        shapes = new Renderer2d(graphics, unitsPerPixel);
        graphics.pose().scale(viewport.pixelScale() * unitsPerPixel);
    }

    public GuiGraphicsExtractor graphics() {
        return graphics;
    }

    public GuiViewport viewport() {
        return viewport;
    }

    public float width() {
        return viewport.width();
    }

    public float height() {
        return viewport.height();
    }

    public float pixel() {
        return viewport.pixel();
    }

    float localPixel() {
        final Matrix3x2fc pose = graphics.pose();
        return unitsPerPixel / (float) Math.hypot(pose.m00(), pose.m01());
    }

    public float snap(float coordinate) {
        return viewport.snap(coordinate);
    }

    public void opacity(float alpha) {
        opacity = Math.clamp(alpha, 0, 1);
    }

    public void rect(float x, float y, float width, float height, int color) {
        gradient(x, y, width, height, color, color, color, color);
    }

    public void roundedRect(float x, float y, float width, float height, float radius, int corners, int color) {
        shapes.roundedQuad(x, y, width, height, radius, corners, faded(color));
    }

    public void roundedTexture(float x, float y, float width, float height, float radius, TextureSetup texture,
                               boolean mirror) {
        final Matrix3x2fStack pose = graphics.pose();
        pose.pushMatrix().translate(mirror ? x + width : x, y).scale(mirror ? -1 : 1, 1);
        try {
            shapes.roundedTexture(width, height, radius, texture, faded(0xffffffff));
        } finally {
            pose.popMatrix();
        }
    }

    public void outline(float x, float y, float width, float height, float radius, float stroke, int color) {
        if (!(stroke > 0) || !(width > 0 && height > 0)) {
            return;
        }
        if (radius > 0) {
            shapes.outlineRoundedQuad(x, y, width, height, radius, Renderer2d.ALL_CORNERS, stroke, faded(color));
        } else if (stroke * 2 >= Math.min(width, height)) {
            rect(x, y, width, height, color);
        } else {
            rect(x, y, width, stroke, color);
            rect(x, y + height - stroke, width, stroke, color);
            rect(x, y + stroke, stroke, height - 2 * stroke, color);
            rect(x + width - stroke, y + stroke, stroke, height - 2 * stroke, color);
        }
    }

    public void line(float x1, float y1, float x2, float y2, float stroke, int color) {
        shapes.line(x1, y1, x2, y2, stroke, faded(color));
    }

    public void gradient(float x, float y, float width, float height, int top, int bottom) {
        gradient(x, y, width, height, top, bottom, bottom, top);
    }

    public void gradient(float x, float y, float width, float height,
                         int topLeft, int bottomLeft, int bottomRight, int topRight) {
        if (!(width > 0 && height > 0) || opacity == 0
                || ((topLeft | bottomLeft | bottomRight | topRight) >>> 24) == 0) {
            return;
        }
        Quad quad = quad(x, y, width, height);
        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle bounds = visibleBounds(quad, scissor);
        if (bounds != null) {
            graphics.guiRenderState.addGuiElement(new QuadElement(GuiPipeline.DEFAULT, TextureSetup.noTexture(),
                    quad, faded(topLeft), faded(bottomLeft), faded(bottomRight), faded(topRight), scissor, bounds));
        }
    }

    public void backdrop(float x, float y, float width, float height) {
        backdrop(x, y, width, height, 255, 255);
    }

    public void searchBackdrop(float x, float y, float width, float height) {
        backdrop(x, y, width, height, 230, 214);
    }

    private void backdrop(float x, float y, float width, float height, int saturation, int brightness) {
        int alphaByte = Math.round(opacity * 255);
        if (alphaByte == 0 || !(width > 0 && height > 0)) {
            return;
        }
        Quad quad = quad(x, y, width, height);
        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle bounds = visibleBounds(quad, scissor);
        if (bounds != null) {
            if (backdropTexture == null) {
                backdropTexture = captureBackdrop.get();
            }
            // The picker shader reads saturation, brightness, and opacity from vertex color.
            int effect = alphaByte << 24 | saturation << 16 | brightness << 8;
            graphics.guiRenderState.addGuiElement(new QuadElement(BACKDROP, backdropTexture,
                    quad, effect, effect, effect, effect, scissor, bounds));
        }
    }

    public Clip clip(float x, float y, float width, float height) {
        ScreenRectangle bounds = width > 0 && height > 0 ? quad(x, y, width, height).bounds(true)
                : ScreenRectangle.empty();
        graphics.scissorStack.push(bounds);
        return graphics.scissorStack::pop;
    }

    public void text(String text, float x, float baselineY, float size, FontRenderer.Weight weight, int color) {
        FontRenderer.draw(graphics, text, x, baselineY, size, weight, faded(color));
    }

    public void text(String text, float x, float baselineY, float size, FontRenderer.Weight weight, int color,
                     float letterSpacing) {
        FontRenderer.draw(graphics, text, x, baselineY, size, weight, faded(color), letterSpacing);
    }

    public int faded(int color) {
        return color & 0x00FFFFFF | Math.round((color >>> 24) * opacity) << 24;
    }

    private Quad quad(float x, float y, float width, float height) {
        return new Quad(new Matrix3x2f(graphics.pose()), x, y, x + width, y + height);
    }

    private ScreenRectangle visibleBounds(Quad quad, ScreenRectangle scissor) {
        return quad.bounds(false).intersection(scissor == null ? framebuffer : scissor);
    }

    @FunctionalInterface
    public interface Clip extends AutoCloseable {
        @Override
        void close();
    }

    private record Quad(Matrix3x2fc pose, float left, float top, float right, float bottom) {
        private ScreenRectangle bounds(boolean snap) {
            float leftX = pose.m00() * left;
            float rightX = pose.m00() * right;
            float topX = pose.m10() * top;
            float bottomX = pose.m10() * bottom;
            float leftY = pose.m01() * left;
            float rightY = pose.m01() * right;
            float topY = pose.m11() * top;
            float bottomY = pose.m11() * bottom;
            float minX = Math.min(leftX, rightX) + Math.min(topX, bottomX) + pose.m20();
            float maxX = Math.max(leftX, rightX) + Math.max(topX, bottomX) + pose.m20();
            float minY = Math.min(leftY, rightY) + Math.min(topY, bottomY) + pose.m21();
            float maxY = Math.max(leftY, rightY) + Math.max(topY, bottomY) + pose.m21();
            int x = snap ? Math.round(minX) : (int) Math.floor(minX);
            int y = snap ? Math.round(minY) : (int) Math.floor(minY);
            int right = snap ? Math.round(maxX) : (int) Math.ceil(maxX);
            int bottom = snap ? Math.round(maxY) : (int) Math.ceil(maxY);
            return new ScreenRectangle(x, y, right - x, bottom - y);
        }

        private void vertex(VertexConsumer vertices, float x, float y, int color) {
            vertices.addVertex(pose.m00() * x + pose.m10() * y + pose.m20(),
                    pose.m01() * x + pose.m11() * y + pose.m21(), 0).setColor(color);
        }
    }

    private record QuadElement(GuiPipeline pipeline, TextureSetup textureSetup, Quad quad,
                               int topLeft, int bottomLeft, int bottomRight, int topRight,
                               ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertices) {
            quad.vertex(vertices, quad.left, quad.top, topLeft);
            quad.vertex(vertices, quad.left, quad.bottom, bottomLeft);
            quad.vertex(vertices, quad.right, quad.bottom, bottomRight);
            quad.vertex(vertices, quad.right, quad.top, topRight);
        }
    }
}
