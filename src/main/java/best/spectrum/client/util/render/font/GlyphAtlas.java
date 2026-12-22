/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import best.spectrum.client.SpectrumClient;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class GlyphAtlas implements AutoCloseable {
    private static final int PAGE_SIZE = 1024;
    private static final int STANDARD_PAGE_LIMIT = 4;
    private static final int LARGE_PAGE_LIMIT = 2;
    private static final int LARGE_EM_PIXELS = 256;

    private final Map<Key, Glyph> glyphs = new HashMap<>();
    private final List<Page> standardPages = new ArrayList<>();
    private final List<Page> largePages = new ArrayList<>();
    private final List<Shelf> pending = new ArrayList<>();
    private final int[] filteredSizes = new int[513];
    private ByteBuffer uploadBuffer;
    private int maxTextureSize;
    private long frame;

    void beginFrame() {
        // A cancelled GUI pass can leave writes pending when its pages become eligible for reuse.
        flush();
        frame++;
    }

    int filteredSize(float pixels) {
        final int target = Math.clamp(Math.round(pixels * 1.35f), 4, filteredSizes.length - 1);
        if (filteredSizes[target] == 0) {
            // Keep a pulsing title on one mask instead of crossing a fixed bucket boundary every cycle.
            final int radius = Math.max(1, target / 10);
            final int end = Math.min(filteredSizes.length - 1, target + radius);
            for (int i = target - radius; i <= end; i++) {
                if (filteredSizes[i] == 0) {
                    filteredSizes[i] = target;
                }
            }
        }
        return filteredSizes[target];
    }

    Glyph get(FontFace face, FontFace.Metrics metrics, int emX, int emY, int shiftX, int shiftY, Glyph previous) {
        // Most occurrences of a Minecraft character share one mask across many frames.
        // Check the page generation first, as its space can be reused after eviction.
        if (previous != null && previous.generation == previous.page.generation
                && previous.key.face == face && previous.key.index == metrics.index()
                && previous.key.emX == emX && previous.key.emY == emY
                && previous.key.shiftX == shiftX && previous.key.shiftY == shiftY) {
            previous.page.usedInFrame = frame;
            return previous;
        }

        final Key key = new Key(face, metrics.index(), emX, emY, shiftX, shiftY);
        final Glyph cached = glyphs.get(key);
        if (cached != null) {
            cached.page.usedInFrame = frame;
            return cached;
        }

        if (maxTextureSize == 0) {
            maxTextureSize = RenderSystem.getDevice().getDeviceInfo().limits()
                    .maxTextureSizeForFormat(GpuFormat.R8_UNORM);
        }

        final FontFace.Bitmap bitmap = face.rasterize(metrics.index(), emX, emY, shiftX, shiftY);
        if (bitmap == null) return null;
        // A transparent texel on all four sides keeps linear filtering inside the glyph's allocation.
        int width = bitmap.width() + 2;
        int height = bitmap.height() + 2;
        // Classify the entire run by em size so a short letter between two tall ones doesn't split a draw.
        final boolean large = Math.max(emX, emY) > LARGE_EM_PIXELS * 64;
        Slot location = reserve(width, height, large);
        if (location == null) {
            return null;
        }

        final Shelf shelf = location.shelf;
        final Page page = shelf.page;
        if (shelf.dirtyHeight == 0) {
            pending.add(shelf);
        }
        shelf.append(location.x, bitmap);
        // Stop at the centers of the transparent border texels, even when rotated or magnified.
        final Glyph glyph = new Glyph(page, page.generation, key, bitmap.left() - 0.5f, bitmap.top() - 0.5f,
                width - 1, height - 1,
                (location.x + 0.5f) / page.width, (shelf.y + 0.5f) / page.height,
                (location.x + width - 0.5f) / page.width, (shelf.y + height - 0.5f) / page.height);
        glyphs.put(key, glyph);
        page.keys.add(key);
        page.usedInFrame = frame;
        return glyph;
    }

    private Slot reserve(int width, int height, boolean largeEm) {
        if (width > maxTextureSize || height > maxTextureSize) {
            return null;
        }
        int standardSize = Math.min(PAGE_SIZE, maxTextureSize);
        boolean large = largeEm || Math.max(width, height) > standardSize;
        List<Page> pages = large ? largePages : standardPages;
        for (Page page : pages) {
            Slot available = page.reserve(width, height);
            if (available != null) {
                return available;
            }
        }

        // A very large heading can be only one shelf tall. Make room for a screen-wide run on that shelf.
        final boolean singleRow = large && height > standardSize / 2;
        final int runWidth = singleRow ? Math.max(width, Minecraft.getInstance().gameRenderer.mainRenderTarget().width) : width;
        final int targetWidth = large ? largePageDimension(runWidth) : standardSize;
        final int targetHeight = large ? largePageDimension(height) : standardSize;
        if (pages.size() < (large ? LARGE_PAGE_LIMIT : STANDARD_PAGE_LIMIT)) {
            final Page page = new Page(targetWidth, targetHeight);
            pages.add(page);
            return page.reserve(width, height);
        }

        // Other extracted strings can still refer to this frame's pages until GUI rendering finishes.
        Page previous = null;
        for (Page page : pages) {
            if (page.usedInFrame < frame && (previous == null || page.usedInFrame < previous.usedInFrame)) {
                previous = page;
            }
        }
        if (previous == null) {
            if (large && width <= standardSize && height <= standardSize) {
                return reserve(width, height, false);
            }
            return null;
        }

        previous.generation++;
        previous.keys.forEach(glyphs::remove);
        previous.keys.clear();
        previous.shelves.clear();
        previous.shelfBottom = 0;
        if (previous.width < targetWidth || previous.height < targetHeight) {
            final Page replacement = new Page(Math.max(targetWidth, previous.width), Math.max(targetHeight, previous.height));
            pages.set(pages.indexOf(previous), replacement);
            previous.close();
            previous = replacement;
        }
        return previous.reserve(width, height);
    }

    private int largePageDimension(int glyphDimension) {
        int granularity = 256;
        return Math.min(maxTextureSize, Math.max(PAGE_SIZE, Math.ceilDiv(glyphDimension, granularity) * granularity));
    }

    ByteBuffer prepareUpload(int bytes) {
        if (uploadBuffer == null || uploadBuffer.capacity() < bytes) {
            uploadBuffer = MemoryUtil.memRealloc(uploadBuffer, bytes);
        }
        return uploadBuffer.clear().limit(bytes);
    }

    // Consecutive new glyphs share one transfer per shelf. Cached frames never open an encoder.
    void flush() {
        if (pending.isEmpty()) return;
        final CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        for (final Shelf shelf : pending) {
            final int width = shelf.right - shelf.uploaded;
            final int height = shelf.dirtyHeight;
            // RenderPearl shares staging memory with RGBA8 copies, which require four-byte alignment.
            final int bytes = Math.multiplyExact(width, height);
            prepareUpload(Math.ceilDiv(bytes, 4) * 4);
            for (int y = 0; y < height; y++) {
                uploadBuffer.put(y * width, shelf.coverage, y * shelf.page.width + shelf.uploaded, width);
            }
            encoder.writeToTexture(shelf.page.texture, uploadBuffer, 0, 0, shelf.uploaded, shelf.y, width, height);
            shelf.uploaded = shelf.right;
            shelf.dirtyHeight = 0;
        }
        pending.clear();
    }

    @Override
    public void close() {
        standardPages.forEach(Page::close);
        largePages.forEach(Page::close);
        MemoryUtil.memFree(uploadBuffer);
    }

    private record Key(FontFace face, int index, int emX, int emY, int shiftX, int shiftY) {
    }

    record Glyph(Page page, int generation, Key key, float left, float top, int width, int height,
                 float u0, float v0, float u1, float v1) {
    }

    private record Slot(Shelf shelf, int x) {
    }

    static final class Page implements AutoCloseable {
        private final GpuTexture texture;
        private final GpuTextureView view;
        private final TextureSetup textureSetup;
        private final int width;
        private final int height;
        private final List<Key> keys = new ArrayList<>();
        private final List<Shelf> shelves = new ArrayList<>();
        private int shelfBottom;
        private int generation;
        private long usedInFrame = -1;

        private Page(int width, int height) {
            this.width = width;
            this.height = height;
            final GpuDevice device = RenderSystem.getDevice();
            final GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            texture = device.createTexture(SpectrumClient.CAPITALIZED_MOD_ID + " glyph atlas",
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.R8_UNORM, width, height, 1, 1);
            try {
                view = device.createTextureView(texture);
            } catch (RuntimeException | Error failure) {
                texture.close();
                throw failure;
            }
            textureSetup = TextureSetup.singleTexture(view, sampler);
        }

        private Slot reserve(int width, int height) {
            if (width > this.width || height > this.height) {
                return null;
            }
            Shelf best = null;
            for (Shelf shelf : shelves) {
                if (width <= this.width - shelf.right && height <= shelf.height
                        && (best == null || shelf.height < best.height)) {
                    best = shelf;
                }
            }
            if (best == null) {
                if (height > this.height - shelfBottom) {
                    return null;
                }
                best = new Shelf(this, shelfBottom, height);
                shelves.add(best);
                shelfBottom += height;
            }

            final Slot slot = new Slot(best, best.right);
            best.right += width;
            return slot;
        }

        TextureSetup textureSetup() {
            return textureSetup;
        }

        @Override
        public void close() {
            view.close();
            texture.close();
        }
    }

    private static final class Shelf {
        private final Page page;
        private final int y;
        private final int height;
        private final byte[] coverage;
        private int right;
        private int uploaded;
        private int dirtyHeight;

        private Shelf(Page page, int y, int height) {
            this.page = page;
            this.y = y;
            this.height = height;
            coverage = new byte[Math.multiplyExact(page.width, height)];
        }

        private void append(int x, FontFace.Bitmap bitmap) {
            for (int row = 0; row < bitmap.height(); row++) {
                bitmap.coverage().get(bitmap.rowStart(row), coverage, (row + 1) * page.width + x + 1, bitmap.width());
            }
            dirtyHeight = Math.max(dirtyHeight, bitmap.height() + 2);
        }
    }
}
