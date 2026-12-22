/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.variant.GuiRenderPipelineVariant;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2f;
import org.joml.Vector2d;
import org.joml.Vector2fc;

import java.util.Iterator;
import java.util.List;

public final class Renderer2d {
    public static final int TOP_LEFT = 1;
    public static final int TOP_RIGHT = 1 << 1;
    public static final int BOTTOM_RIGHT = 1 << 2;
    public static final int BOTTOM_LEFT = 1 << 3;
    public static final int ALL_CORNERS = TOP_LEFT | TOP_RIGHT | BOTTOM_RIGHT | BOTTOM_LEFT;

    private static final VertexFormat VERTEX_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .addAttribute("UV3", GpuFormat.RG32_FLOAT)
            .addAttribute("LineWidth", GpuFormat.R32_FLOAT)
            .build();
    private static final GuiPipeline PIPELINE = GuiPipeline.of(() -> shapePipeline("renderer_2d").build());
    private static final GuiPipeline TEXTURED = GuiPipeline.of(() -> shapePipeline("renderer_2d_textured")
            .withShaderDefine("TEXTURED")
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0).build());
    static final GuiPipeline TRIANGLES = GuiPipeline.of(() -> RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("spectrum", "pipeline/gui_triangles"))
            .withVertexShader("core/gui")
            .withFragmentShader("core/gui")
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withColorTargetState(GuiRenderPipelineVariant.DEFAULT.colorTargetState())
            .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .build());

    private final GuiGraphicsExtractor graphics;
    private final float guiUnitsPerPixel;

    public Renderer2d(GuiGraphicsExtractor graphics) {
        this(graphics, 0);
    }

    Renderer2d(GuiGraphicsExtractor graphics, float guiUnitsPerPixel) {
        this.graphics = graphics;
        this.guiUnitsPerPixel = guiUnitsPerPixel;
    }

    private static RenderPipeline.Builder shapePipeline(String name) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("spectrum", "pipeline/" + name))
                .withVertexShader(Identifier.fromNamespaceAndPath("spectrum", "core/gui_shape_transform"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("spectrum", "core/gui_shape_coverage"))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withColorTargetState(GuiRenderPipelineVariant.DEFAULT.colorTargetState())
                .withVertexBinding(0, VERTEX_FORMAT)
                .withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false);
    }

    void roundedTexture(float width, float height, float radius, TextureSetup texture, int color) {
        submit(width / 2, height / 2, width / 2, height / 2, 0, radius, ALL_CORNERS, 0, false, color, texture);
    }

    public void quad(float x, float y, float width, float height, int color) {
        roundedQuad(x, y, width, height, 0, 0, color);
    }

    public void roundedQuad(float x, float y, float width, float height, float radius, int corners, int color) {
        rectangle(x, y, width, height, radius, corners, 0, color);
    }

    public void outlineQuad(float x, float y, float width, float height, float strokeWidth, int color) {
        outlineRoundedQuad(x, y, width, height, 0, 0, strokeWidth, color);
    }

    public void outlineRoundedQuad(float x, float y, float width, float height, float radius, int corners,
                                   float strokeWidth, int color) {
        if (strokeWidth > 0) {
            rectangle(x, y, width, height, radius, corners, strokeWidth, color);
        }
    }

    public void ellipse(float centerX, float centerY, float radiusX, float radiusY, int color) {
        submit(centerX, centerY, radiusX, radiusY, 0, 0, 0, 0, true, color, null);
    }

    public void circle(float centerX, float centerY, float radius, int color) {
        ellipse(centerX, centerY, radius, radius, color);
    }

    public void triangle(float x1, float y1, float x2, float y2, float x3, float y3, int color) {
        submitTriangles(new float[] {x1, y1, x2, y2, x3, y3}, color);
    }

    public void convexPolygon(List<? extends Vector2fc> points, int color) {
        int size = points.size();
        if (size < 3 || (color >>> 24) == 0) {
            return;
        }

        float[] vertices = new float[(size - 2) * 6];
        final Iterator<? extends Vector2fc> iterator = points.iterator();
        Vector2fc first = iterator.next();
        Vector2fc previous = iterator.next();
        for (int i = 0; iterator.hasNext(); i += 6) {
            Vector2fc next = iterator.next();
            vertices[i] = first.x();
            vertices[i + 1] = first.y();
            vertices[i + 2] = previous.x();
            vertices[i + 3] = previous.y();
            vertices[i + 4] = next.x();
            vertices[i + 5] = next.y();
            previous = next;
        }
        submitTriangles(vertices, color);
    }

    public void ring(float centerX, float centerY, float innerRadius, float outerRadius, int color) {
        if (innerRadius < 0 || !(outerRadius > innerRadius) || !Float.isFinite(outerRadius)
                || (color >>> 24) == 0) {
            return;
        }
        if (innerRadius == 0) {
            circle(centerX, centerY, outerRadius, color);
            return;
        }

        int steps = ShapeGeometry.arcSteps(ShapeGeometry.TAU);
        float[] vertices = new float[steps * 12];
        Vector2d first = ShapeGeometry.ellipsePoint(0);
        Vector2d previous = first;
        for (int step = 1; step <= steps; step++) {
            Vector2d next = step == steps ? first : ShapeGeometry.ellipsePoint(ShapeGeometry.TAU * step / steps);
            int i = (step - 1) * 12;
            arcVertex(vertices, i, centerX, centerY, innerRadius, previous);
            arcVertex(vertices, i + 2, centerX, centerY, outerRadius, previous);
            arcVertex(vertices, i + 4, centerX, centerY, outerRadius, next);
            arcVertex(vertices, i + 6, centerX, centerY, innerRadius, previous);
            arcVertex(vertices, i + 8, centerX, centerY, outerRadius, next);
            arcVertex(vertices, i + 10, centerX, centerY, innerRadius, next);
            previous = next;
        }
        submitTriangles(vertices, color);
    }

    public void sector(float centerX, float centerY, float radius, double startAngle, double sweepAngle, int color) {
        if (!(radius > 0) || !Float.isFinite(radius) || !Double.isFinite(startAngle) || !Double.isFinite(sweepAngle)
                || sweepAngle == 0 || (color >>> 24) == 0) {
            return;
        }
        if (Math.abs(sweepAngle) >= ShapeGeometry.TAU) {
            circle(centerX, centerY, radius, color);
            return;
        }

        double start = startAngle % ShapeGeometry.TAU;
        int steps = ShapeGeometry.arcSteps(sweepAngle);
        float[] vertices = new float[steps * 6];
        Vector2d previous = ShapeGeometry.ellipsePoint(start);
        for (int step = 1; step <= steps; step++) {
            Vector2d next = ShapeGeometry.ellipsePoint(start + sweepAngle * step / steps);
            int i = (step - 1) * 6;
            vertices[i] = centerX;
            vertices[i + 1] = centerY;
            arcVertex(vertices, i + 2, centerX, centerY, radius, previous);
            arcVertex(vertices, i + 4, centerX, centerY, radius, next);
            previous = next;
        }
        submitTriangles(vertices, color);
    }

    public void grid(float x, float y, float width, float height, int columns, int rows, float lineWidth, int color) {
        if (!(width > 0) || !(height > 0) || !(lineWidth > 0) || columns < 1 || rows < 1
                || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(lineWidth)
                || !Float.isFinite(x + width) || !Float.isFinite(y + height) || (color >>> 24) == 0) {
            return;
        }

        for (long column = 0; column <= columns; column++) {
            float lineX = x + width * ((float) column / columns);
            line(lineX, y, lineX, y + height, lineWidth, color);
        }
        for (long row = 0; row <= rows; row++) {
            float lineY = y + height * ((float) row / rows);
            line(x, lineY, x + width, lineY, lineWidth, color);
        }
    }

    public void line(float x1, float y1, float x2, float y2, float width, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float radius = width * 0.5f;
        float halfLength = (float) (Math.hypot(dx, dy) * 0.5);
        float angle = (float) Math.atan2(dy, dx);
        submit(x1 + dx * 0.5f, y1 + dy * 0.5f, halfLength + radius, radius, angle,
                radius, ALL_CORNERS, 0, false, color, null);
    }

    private static void arcVertex(float[] vertices, int index, float x, float y, float radius, Vector2d direction) {
        vertices[index] = (float) (x + direction.x * radius);
        vertices[index + 1] = (float) (y + direction.y * radius);
    }

    private void submitTriangles(float[] positions, int color) {
        if ((color >>> 24) == 0) {
            return;
        }

        Matrix3x2f pose = graphics.pose();
        float determinant = pose.determinant();
        if (determinant == 0 || !Float.isFinite(determinant)) {
            return;
        }

        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < positions.length; i += 2) {
            float x = pose.m00() * positions[i] + pose.m10() * positions[i + 1] + pose.m20();
            float y = pose.m01() * positions[i] + pose.m11() * positions[i + 1] + pose.m21();
            if (!Float.isFinite(x) || !Float.isFinite(y)) {
                return;
            }
            positions[i] = x;
            positions[i + 1] = y;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }

        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle bounds = clippedBounds(minX, minY, maxX, maxY, scissor);
        if (bounds != null) {
            graphics.guiRenderState.addGuiElement(new TriangleMesh(positions, color, scissor, bounds));
        }
    }

    private void rectangle(float x, float y, float width, float height, float radius, int corners, float strokeWidth,
                           int color) {
        float halfWidth = width * 0.5f;
        float halfHeight = height * 0.5f;
        submit(x + halfWidth, y + halfHeight, halfWidth, halfHeight, 0, radius, corners, strokeWidth, false, color, null);
    }

    private void submit(float centerX, float centerY, float halfWidth, float halfHeight, float angle,
                        float radius, int corners, float strokeWidth, boolean ellipse, int color, TextureSetup texture) {
        if (halfWidth <= 0 || halfHeight <= 0 || (color >>> 24) == 0
                || !Float.isFinite(centerX) || !Float.isFinite(centerY)
                || !Float.isFinite(halfWidth) || !Float.isFinite(halfHeight)
                || !Float.isFinite(radius) || !Float.isFinite(strokeWidth)) {
            return;
        }

        Matrix3x2f pose = new Matrix3x2f(graphics.pose()).translate(centerX, centerY);
        if (angle != 0) {
            pose.rotate(angle);
        }
        float determinant = Math.abs(pose.determinant());
        if (!(determinant > 0) || !Float.isFinite(determinant)) {
            return;
        }

        // Map a framebuffer pixel back into shape coordinates so the coverage ramp fits inside the mesh.
        float pixel = guiUnitsPerPixel == 0 ? 1f / Minecraft.getInstance().getWindow().getGuiScale() : guiUnitsPerPixel;
        float meshX = halfWidth + pixel * (Math.abs(pose.m11()) + Math.abs(pose.m10())) / determinant;
        float meshY = halfHeight + pixel * (Math.abs(pose.m00()) + Math.abs(pose.m01())) / determinant;
        float extentX = Math.abs(pose.m00()) * meshX + Math.abs(pose.m10()) * meshY;
        float extentY = Math.abs(pose.m01()) * meshX + Math.abs(pose.m11()) * meshY;
        if (!Float.isFinite(extentX) || !Float.isFinite(extentY)
                || !Float.isFinite(pose.m20()) || !Float.isFinite(pose.m21())) {
            return;
        }

        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle bounds = clippedBounds(pose.m20() - extentX, pose.m21() - extentY,
                pose.m20() + extentX, pose.m21() + extentY, scissor);
        if (bounds == null) {
            return;
        }

        float inradius = Math.min(halfWidth, halfHeight);
        graphics.guiRenderState.addGuiElement(new Shape(pose, meshX, meshY, halfWidth, halfHeight,
                Math.clamp(radius, 0, inradius), corners & ALL_CORNERS, strokeWidth < inradius ? strokeWidth : 0,
                ellipse, color, texture, scissor, bounds));
    }

    private ScreenRectangle clippedBounds(float minX, float minY, float maxX, float maxY, ScreenRectangle scissor) {
        int left = Mth.floor(Math.max(0, minX));
        int top = Mth.floor(Math.max(0, minY));
        int right = Mth.ceil(Math.min(graphics.guiWidth(), maxX));
        int bottom = Mth.ceil(Math.min(graphics.guiHeight(), maxY));
        if (left >= right || top >= bottom) {
            return null;
        }

        ScreenRectangle bounds = new ScreenRectangle(left, top, right - left, bottom - top);
        return scissor == null ? bounds : bounds.intersection(scissor);
    }

    private record TriangleMesh(float[] positions, int color, ScreenRectangle scissorArea,
                                ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return TRIANGLES;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            assert positions.length % 6 == 0;
            for (int i = 0; i < positions.length; i += 2) {
                vertices.addVertex(positions[i], positions[i + 1], 0).setColor(color);
            }
        }
    }

    private record Shape(Matrix3x2f pose, float meshX, float meshY, float halfWidth, float halfHeight,
                         float radius, int corners, float strokeWidth, boolean ellipse, int color, TextureSetup texture,
                         ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return texture == null ? PIPELINE : TEXTURED;
        }

        @Override
        public TextureSetup textureSetup() {
            return texture == null ? TextureSetup.noTexture() : texture;
        }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            assert strokeWidth >= 0 && strokeWidth < Math.min(halfWidth, halfHeight);
            vertex(vertices, -meshX, -meshY);
            vertex(vertices, -meshX, meshY);
            vertex(vertices, meshX, meshY);
            vertex(vertices, meshX, -meshY);
        }

        private void vertex(VertexConsumer vertices, float x, float y) {
            // This GUI pipeline uses a fixed depth, leaving the position's Z component available for the radius.
            vertices.addVertex(pose.m00() * x + pose.m10() * y + pose.m20(),
                            pose.m01() * x + pose.m11() * y + pose.m21(), radius)
                    .setColor(color)
                    .setUv(x, y)
                    .setUv1(corners, ellipse ? 1 : 0)
                    .setUv3(halfWidth, halfHeight)
                    .setLineWidth(strokeWidth);
        }
    }
}
