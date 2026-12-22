/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.renderer.texture.DynamicAtlasTree;
import net.minecraft.client.renderer.texture.DynamicAtlasTreeSlot;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4fc;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** World labels can move from close-up to a few pixels high with no change to the submitted text. */
final class WorldGlyphAtlas implements AutoCloseable {
    private static final int PAGE_SIZE = 1024;
    private static final int CACHED_PAGES = 4;
    private static final int EM_PIXELS = 108;
    private static final int LEVELS = 4;
    private static final int ALIGNMENT = 1 << (LEVELS - 1);
    private static final int BORDER = WorldGlyphMask.RADIUS * 2;
    private final WorldGlyphMask mask = new WorldGlyphMask();
    private final TextureManager textures;
    private final GlyphAtlas staging;
    private final List<Page> pages = new ArrayList<>();
    private long frame;
    private long nextPageId;

    WorldGlyphAtlas(TextureManager textures, GlyphAtlas staging) {
        this.textures = textures;
        this.staging = staging;
    }

    void beginFrame() {
        frame++;
        // A multilingual scene can keep the last page live after earlier pages become idle.
        for (int i = pages.size() - 1; i >= 0 && pages.size() > CACHED_PAGES; i--) {
            if (pages.get(i).usedInFrame < frame - 1) {
                pages.remove(i).close();
            }
        }
    }

    Glyph get(FontFace face, FontFace.Metrics metrics, float size, Glyph previous) {
        if (previous != null && previous.generation == previous.page.generation) {
            previous.page.usedInFrame = frame;
            return previous;
        }
        return bake(face, metrics.index(), size);
    }

    private Glyph bake(FontFace face, int index, float size) {
        final FontFace.Bitmap bitmap = face.rasterize(index, EM_PIXELS * 64, EM_PIXELS * 64, 0, 0);
        if (bitmap == null) return null;

        // Align every allocation at all mip levels and keep the bilinear footprint inside the slot.
        final int width = padded(bitmap.width());
        final int height = padded(bitmap.height());
        if (width > PAGE_SIZE || height > PAGE_SIZE) return null;
        Page oldest = null;
        for (final Page page : pages) {
            final DynamicAtlasTreeSlot slot = page.tree.insert(width, height, 0);
            if (slot != null) return stitch(page, slot, bitmap, size);
            if (page.usedInFrame < frame - 1 && (oldest == null || page.usedInFrame < oldest.usedInFrame)) {
                oldest = page;
            }
        }
        final Page page;
        if (pages.size() >= CACHED_PAGES && oldest != null) {
            page = oldest;
            page.generation++;
            page.tree = new DynamicAtlasTree(0, 0, PAGE_SIZE, PAGE_SIZE);
        } else {
            page = new Page();
            pages.add(page);
        }
        return stitch(page, page.tree.insert(width, height, 0), bitmap, size);
    }

    private static int padded(int pixels) {
        return Math.ceilDiv(pixels + 2 * BORDER, ALIGNMENT) * ALIGNMENT;
    }

    private Glyph stitch(Page page, DynamicAtlasTreeSlot slot, FontFace.Bitmap bitmap, float size) {
        page.usedInFrame = frame;
        int width = slot.width();
        int height = slot.height();
        final ByteBuffer pixels = staging.prepareUpload(width * height * 2);
        mask.write(bitmap, BORDER, width, height, pixels);

        final CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        for (int level = 0; level < LEVELS; level++) {
            if (level > 0) {
                WorldGlyphMask.downsample(pixels, width, height);
                width /= 2;
                height /= 2;
            }
            pixels.clear().limit(Math.ceilDiv(width * height * 2, 4) * 4);
            encoder.writeToTexture(page.resources.texture(), pixels, level, 0,
                    slot.x() >> level, slot.y() >> level, width, height);
        }

        final float padding = WorldGlyphMask.RADIUS;
        final float unit = size / EM_PIXELS;
        final float u = (slot.x() + BORDER - padding) / PAGE_SIZE;
        final float v = (slot.y() + BORDER - padding) / PAGE_SIZE;
        final float left = (bitmap.left() - padding) * unit;
        final float top = GlyphProvider.BASELINE + (bitmap.top() - padding) * unit;
        final float w = bitmap.width() + padding * 2;
        final float h = bitmap.height() + padding * 2;
        return new Glyph(page, page.generation, u, u + w / PAGE_SIZE, v, v + h / PAGE_SIZE,
                left, left + w * unit, top, top + h * unit);
    }

    record Glyph(Page page, long generation, float u0, float u1, float v0, float v1,
                 float left, float right, float top, float bottom) {
        void draw(Matrix4fc pose, VertexConsumer vertices, float x, float y, float z, boolean italic,
                  int color, int outline, int light, boolean gui) {
            final float x0 = x + (italic ? 1 - top * 0.25f : 0);
            final float x1 = x + (italic ? 1 - bottom * 0.25f : 0);
            vertex(pose, vertices, x0 + left, y + top, z, u0, v0, color, outline, light, gui);
            vertex(pose, vertices, x1 + left, y + bottom, z, u0, v1, color, outline, light, gui);
            vertex(pose, vertices, x1 + right, y + bottom, z, u1, v1, color, outline, light, gui);
            vertex(pose, vertices, x0 + right, y + top, z, u1, v0, color, outline, light, gui);
        }

        private static void vertex(Matrix4fc pose, VertexConsumer vertices, float x, float y, float z,
                                   float u, float v, int color, int outline, int light, boolean gui) {
            vertices.addVertex(pose, x, y, z).setColor(color).setUv(u, v);
            if (!gui) {
                vertices.setLight(light).setOverlay(outline);
            }
        }
    }

    @Override
    public void close() {
        for (final Page page : pages) {
            page.close();
        }
        pages.clear();
    }

    final class Page {
        private DynamicAtlasTree tree = new DynamicAtlasTree(0, 0, PAGE_SIZE, PAGE_SIZE);
        private long generation;
        private long usedInFrame;
        private final Identifier id;
        final GlyphRenderTypes types;
        final TextureResources resources;

        private Page() {
            id = Identifier.fromNamespaceAndPath("spectrum", "font/game/" + nextPageId++);
            types = WorldTextPipeline.types(id);
            final GpuDevice device = RenderSystem.getDevice();
            final GpuTexture texture = device.createTexture(id.toString(),
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RG8_UNORM, PAGE_SIZE, PAGE_SIZE, 1, LEVELS);
            resources = new TextureResources(texture, device.createTextureView(texture),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true));
            textures.registerProvider(id, new ExternalTextureProvider(resources));
        }

        private void close() {
            generation++;
            textures.release(id);
            resources.close();
        }
    }
}
