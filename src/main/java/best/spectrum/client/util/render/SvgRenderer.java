/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.joml.Matrix3x2fc;
import org.joml.Vector2d;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/** Caches a tintable mesh for the simple closed paths used by bundled SVG icons. */
public final class SvgRenderer {
    private static final float MAX_EDGE_FRACTION = 0.035f;
    private static final ScreenRectangle UNIT = new ScreenRectangle(0, 0, 1, 1);

    private final Vertex[] vertices;
    private final float rotationScale;

    private SvgRenderer(List<Vertex> mesh) {
        vertices = mesh.toArray(Vertex[]::new);
        // Fit the outermost point at every angle without resizing the icon as it turns.
        double radius = 0.5;
        for (final Vertex vertex : vertices) {
            radius = Math.max(radius, Math.hypot(vertex.x - 0.5, vertex.y - 0.5));
        }
        rotationScale = (float) (0.5 / radius);
    }

    /** Loads a classpath resource. Supports direct child paths with absolute M, L, H, V and Z commands. */
    public static SvgRenderer load(String resourcePath) {
        try (final InputStream stream = SvgRenderer.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IOException("Missing classpath resource");
            }

            final DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            final Element svg = factory.newDocumentBuilder().parse(stream).getDocumentElement();
            final String[] viewBox = svg.getAttribute("viewBox").strip().split("[\\s,]+");
            if (!svg.getTagName().equals("svg") || viewBox.length != 4) {
                throw new IllegalArgumentException("Expected an SVG with a viewBox");
            }

            final double width = number(viewBox[2]);
            final double height = number(viewBox[3]);
            if (!(width > 0 && height > 0)) {
                throw new IllegalArgumentException("Expected a positive SVG viewBox");
            }
            final double size = Math.max(width, height);
            final double x = number(viewBox[0]) - (size - width) / 2;
            final double y = number(viewBox[1]) - (size - height) / 2;

            final List<Vertex> mesh = new ArrayList<>();
            for (Node node = svg.getFirstChild(); node != null; node = node.getNextSibling()) {
                if (!(node instanceof Element path)) continue;
                if (!path.getTagName().equals("path")) {
                    throw new IllegalArgumentException("Expected a direct SVG path");
                }
                final List<Vector2d> points = polygon(path.getAttribute("d"), x, y, size);
                appendMesh(mesh, points);
            }
            if (mesh.isEmpty()) {
                throw new IllegalArgumentException("Expected at least one SVG path");
            }
            return new SvgRenderer(mesh);
        } catch (IOException | SAXException | ParserConfigurationException | IllegalArgumentException exception) {
            throw new IllegalArgumentException("Cannot load SVG " + resourcePath, exception);
        }
    }

    public void draw(GuiCanvas canvas, float x, float y, float size, int color) {
        final GuiGraphicsExtractor graphics = canvas.graphics();
        final int argb = canvas.faded(color);
        if (!(size > 0) || !Float.isFinite(size) || (argb >>> 24) == 0) return;

        final Matrix3x2f pose = new Matrix3x2f(graphics.pose()).translate(x, y).scale(size);
        final ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle bounds = UNIT.transformMaxBounds(pose).expandInAllDirections(1);
        if (scissor != null) {
            bounds = bounds.intersection(scissor);
            if (bounds == null) return;
        }
        final float edge = Math.min(.5f * canvas.localPixel() / size, MAX_EDGE_FRACTION);
        graphics.guiRenderState.addGuiElement(new Mesh(vertices, pose, edge, argb, scissor, bounds));
    }

    public void drawRotated(GuiCanvas canvas, float x, float y, float size, float radians, int color) {
        final float fitted = size * rotationScale;
        final Matrix3x2fStack pose = canvas.graphics().pose();
        pose.pushMatrix().translate(x + size / 2, y + size / 2).rotate(radians);
        try {
            draw(canvas, -fitted / 2, -fitted / 2, fitted, color);
        } finally {
            pose.popMatrix();
        }
    }

    private static List<Vector2d> polygon(String path, double originX, double originY, double size) {
        final String[] tokens = path.replaceAll("([MLHVZ])", " $1 ").strip().split("[\\s,]+");
        if (tokens.length < 8 || !tokens[0].equals("M") || !tokens[tokens.length - 1].equals("Z")) {
            throw new IllegalArgumentException("Expected one closed polygon per SVG path");
        }

        final List<Vector2d> points = new ArrayList<>();
        double x = number(tokens[1]);
        double y = number(tokens[2]);
        points.add(new Vector2d((x - originX) / size, (y - originY) / size));
        for (int i = 3; i < tokens.length - 1;) {
            final String command = tokens[i++];
            switch (command) {
                case "L" -> {
                    x = number(tokens[i++]);
                    y = number(tokens[i++]);
                }
                case "H" -> x = number(tokens[i++]);
                case "V" -> y = number(tokens[i++]);
                default -> throw new IllegalArgumentException("Unsupported SVG path command " + command);
            }
            points.add(new Vector2d((x - originX) / size, (y - originY) / size));
        }
        return points;
    }

    private static double number(String text) {
        final double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Expected a finite SVG coordinate");
        }
        return value;
    }

    private static void appendMesh(List<Vertex> mesh, List<Vector2d> points) {
        final int count = points.size();
        double signedArea = 0;
        for (int i = 0; i < count; i++) {
            final Vector2d current = points.get(i);
            final Vector2d next = points.get((i + 1) % count);
            signedArea += current.x * next.y - current.y * next.x;
        }
        if (signedArea < 0) {
            Collections.reverse(points);
        }

        final Vertex[] inner = new Vertex[count];
        final Vertex[] outer = new Vertex[count];
        final List<Vector2d> inset = new ArrayList<>();
        final List<Integer> polygon = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            final Vector2d point = points.get(i);
            final Vector2d incoming = new Vector2d(point).sub(points.get((i + count - 1) % count)).normalize();
            final Vector2d outgoing = new Vector2d(points.get((i + 1) % count)).sub(point).normalize();
            // Offset both adjacent edges by one unit and intersect them at the corner.
            final double divisor = 1 + incoming.dot(outgoing);
            final float dx = (float) ((incoming.y + outgoing.y) / divisor);
            final float dy = (float) (-(incoming.x + outgoing.x) / divisor);
            if (!Float.isFinite(dx) || !Float.isFinite(dy)) {
                throw new IllegalArgumentException("Expected a simple SVG polygon");
            }
            inner[i] = new Vertex((float) point.x, (float) point.y, -dx, -dy, false);
            outer[i] = new Vertex((float) point.x, (float) point.y, dx, dy, true);
            inset.add(new Vector2d(point.x - dx * MAX_EDGE_FRACTION, point.y - dy * MAX_EDGE_FRACTION));
            polygon.add(i);
        }

        // Keep the fill tessellation valid when the coverage ramp moves the silhouette inwards.
        while (polygon.size() > 2) {
            boolean clipped = false;
            for (int i = 0; i < polygon.size(); i++) {
                final int a = polygon.get((i + polygon.size() - 1) % polygon.size());
                final int b = polygon.get(i);
                final int c = polygon.get((i + 1) % polygon.size());
                if (!isEar(points, polygon, a, b, c) || !isEar(inset, polygon, a, b, c)) continue;
                triangle(mesh, inner[a], inner[b], inner[c]);
                polygon.remove(i);
                clipped = true;
                break;
            }
            if (!clipped) {
                throw new IllegalArgumentException("Cannot tessellate SVG polygon");
            }
        }
        for (int i = 0; i < count; i++) {
            final int next = (i + 1) % count;
            triangle(mesh, inner[i], outer[i], outer[next]);
            triangle(mesh, inner[i], outer[next], inner[next]);
        }
    }

    private static boolean isEar(List<Vector2d> points, List<Integer> polygon, int a, int b, int c) {
        final Vector2d first = points.get(a);
        final Vector2d middle = points.get(b);
        final Vector2d last = points.get(c);
        if (cross(first, middle, last) <= 0) return false;

        for (final int index : polygon) {
            if (index == a || index == b || index == c) continue;
            final Vector2d point = points.get(index);
            if (cross(first, middle, point) >= 0 && cross(middle, last, point) >= 0
                    && cross(last, first, point) >= 0) {
                return false;
            }
        }
        return true;
    }

    private static double cross(Vector2d a, Vector2d b, Vector2d c) {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    }

    private static void triangle(List<Vertex> mesh, Vertex a, Vertex b, Vertex c) {
        mesh.add(a);
        mesh.add(b);
        mesh.add(c);
    }

    private record Vertex(float x, float y, float dx, float dy, boolean transparent) {
    }

    private record Mesh(Vertex[] vertices, Matrix3x2fc pose, float edge, int color, ScreenRectangle scissorArea,
                        ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public GuiPipeline pipeline() {
            return Renderer2d.TRIANGLES;
        }

        @Override
        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        @Override
        public void buildVertices(VertexConsumer output) {
            for (final Vertex vertex : vertices) {
                final float x = vertex.x + vertex.dx * edge;
                final float y = vertex.y + vertex.dy * edge;
                output.addVertex(pose.m00() * x + pose.m10() * y + pose.m20(),
                                pose.m01() * x + pose.m11() * y + pose.m21(), 0)
                        .setColor(vertex.transparent ? color & 0x00ffffff : color);
            }
        }
    }
}
