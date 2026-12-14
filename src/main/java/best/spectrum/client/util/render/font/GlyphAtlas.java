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
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.render.TextureSetup;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_GlyphSlot;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.util.freetype.FreeType.FT_PIXEL_MODE_GRAY;

final class GlyphAtlas implements AutoCloseable {
    private static final int PAGE_SIZE = 1024;
    private static final int STANDARD_PAGE_LIMIT = 4;
    private static final int LARGE_PAGE_LIMIT = 2;
    private static final int LARGE_GLYPH_THRESHOLD = 128;

    private final Map<Key, Glyph> glyphs = new HashMap<>();
    private final List<Page> standardPages = new ArrayList<>();
    private final List<Page> largePages = new ArrayList<>();
    private ByteBuffer uploadBuffer;
    private int maxTextureSize;
    private long frame;

    void beginFrame() {
        frame++;
    }

    Glyph get(FreeTypeFace face, FreeTypeFace.Metrics metrics, int emX, int emY, int shiftX, int shiftY) {
        Key key = new Key(face, metrics.index(), emX, emY, shiftX, shiftY);
        Glyph cached = glyphs.get(key);
        if (cached != null) {
            cached.page.usedInFrame = frame;
            return cached;
        }

        if (maxTextureSize == 0) {
            maxTextureSize = RenderSystem.getDevice().getDeviceInfo().limits()
                    .maxTextureSizeForFormat(GpuFormat.R8_UNORM);
        }

        final FT_GlyphSlot slot = face.rasterize(metrics.index(), emX, emY, shiftX, shiftY);
        FT_Bitmap bitmap = slot.bitmap();
        if (bitmap.width() == 0 || bitmap.rows() == 0) {
            return null;
        }
        // A transparent texel on all four sides keeps linear filtering inside the glyph's allocation.
        int width = bitmap.width() + 2;
        int height = bitmap.rows() + 2;
        Slot location = reserve(width, height);
        if (location == null) {
            return null;
        }

        Page page = location.page;
        writeBitmap(page.texture, location.x, location.y, bitmap, width, height);
        Glyph glyph = new Glyph(page, slot.bitmap_left() - 1, -slot.bitmap_top() - 1, width, height,
                location.x / (float) page.width, location.y / (float) page.height,
                (location.x + width) / (float) page.width, (location.y + height) / (float) page.height);
        glyphs.put(key, glyph);
        page.keys.add(key);
        page.usedInFrame = frame;
        return glyph;
    }

    private Slot reserve(int width, int height) {
        if (width > maxTextureSize || height > maxTextureSize) {
            return null;
        }
        int standardSize = Math.min(PAGE_SIZE, maxTextureSize);
        boolean large = Math.max(width, height) > Math.min(LARGE_GLYPH_THRESHOLD, standardSize);
        List<Page> pages = large ? largePages : standardPages;
        for (Page page : pages) {
            Slot available = page.reserve(width, height);
            if (available != null) {
                return available;
            }
        }

        int targetWidth = large ? largePageDimension(width) : standardSize;
        int targetHeight = large ? largePageDimension(height) : standardSize;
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
            return null;
        }

        previous.keys.forEach(glyphs::remove);
        previous.keys.clear();
        previous.shelves.clear();
        previous.shelfBottom = 0;
        if (previous.width < width || previous.height < height) {
            final Page replacement = new Page(Math.max(targetWidth, previous.width), Math.max(targetHeight, previous.height));
            pages.set(pages.indexOf(previous), replacement);
            previous.close();
            previous = replacement;
        }
        return previous.reserve(width, height);
    }

    private int largePageDimension(int glyphDimension) {
        int granularity = 256;
        return Math.min(maxTextureSize, Math.max(512, Math.ceilDiv(glyphDimension, granularity) * granularity));
    }

    private void writeBitmap(GpuTexture texture, int x, int y, FT_Bitmap bitmap, int width, int height) {
        if (bitmap.pixel_mode() != FT_PIXEL_MODE_GRAY || Short.toUnsignedInt(bitmap.num_grays()) != 256) {
            throw new IllegalStateException("Expected 8-bit FreeType grayscale coverage");
        }
        int uploadSize = Math.multiplyExact(width, height);
        if (uploadBuffer == null || uploadBuffer.capacity() < uploadSize) {
            uploadBuffer = MemoryUtil.memRealloc(uploadBuffer, uploadSize);
        }
        uploadBuffer.clear().limit(uploadSize);
        long dest = MemoryUtil.memAddress(uploadBuffer);
        long source = MemoryUtil.memAddress(bitmap.buffer(0));
        int pitch = bitmap.pitch();

        MemoryUtil.memSet(dest, 0, width);
        for (int row = 0; row < height - 2; row++) {
            long destRow = dest + (long) (row + 1) * width;
            MemoryUtil.memPutByte(destRow, (byte) 0);
            MemoryUtil.memCopy(source + (long) row * pitch, destRow + 1, width - 2);
            MemoryUtil.memPutByte(destRow + width - 1, (byte) 0);
        }
        MemoryUtil.memSet(dest + (long) (height - 1) * width, 0, width);

        RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, uploadBuffer,
                0, 0, x, y, width, height);
    }

    @Override
    public void close() {
        standardPages.forEach(Page::close);
        largePages.forEach(Page::close);
        MemoryUtil.memFree(uploadBuffer);
    }

    private record Key(FreeTypeFace face, int index, int emX, int emY, int shiftX, int shiftY) {
    }

    record Glyph(Page page, int left, int top, int width, int height, float u0, float v0, float u1, float v1) {
    }

    private record Slot(Page page, int x, int y) {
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
                best = new Shelf(shelfBottom, height);
                shelves.add(best);
                shelfBottom += height;
            }

            final Slot slot = new Slot(this, best.right, best.y);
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
        private final int y;
        private final int height;
        private int right;

        private Shelf(int y, int height) {
            this.y = y;
            this.height = height;
        }
    }
}
