/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FT_Glyph_Metrics;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.util.freetype.FreeType.FT_Done_Face;
import static org.lwjgl.util.freetype.FreeType.FT_ENCODING_UNICODE;
import static org.lwjgl.util.freetype.FreeType.FT_Get_First_Char;
import static org.lwjgl.util.freetype.FreeType.FT_Get_Next_Char;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_BITMAP;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_HINTING;
import static org.lwjgl.util.freetype.FreeType.FT_LOAD_NO_SCALE;
import static org.lwjgl.util.freetype.FreeType.FT_Load_Glyph;
import static org.lwjgl.util.freetype.FreeType.FT_New_Memory_Face;
import static org.lwjgl.util.freetype.FreeType.FT_Outline_Translate;
import static org.lwjgl.util.freetype.FreeType.FT_PIXEL_MODE_GRAY;
import static org.lwjgl.util.freetype.FreeType.FT_RENDER_MODE_NORMAL;
import static org.lwjgl.util.freetype.FreeType.FT_Render_Glyph;
import static org.lwjgl.util.freetype.FreeType.FT_Select_Charmap;
import static org.lwjgl.util.freetype.FreeType.FT_Set_Char_Size;

final class FreeTypeFace implements FontFace {
    private static final String DIRECTORY = "/assets/spectrum/font/";

    private final ByteBuffer fontBytes;
    private final FT_Face face;
    private final float emScale;
    private final Int2IntOpenHashMap glyphIndices = new Int2IntOpenHashMap();
    private final Int2ObjectOpenHashMap<Metrics> glyphMetrics = new Int2ObjectOpenHashMap<>();
    private int currentEmX;
    private int currentEmY;

    FreeTypeFace(long library, String filename) {
        byte[] source;
        try (final InputStream stream = FreeTypeFace.class.getResourceAsStream(DIRECTORY + filename)) {
            if (stream == null) {
                throw new IOException("Missing bundled font " + filename);
            }
            source = stream.readAllBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }

        fontBytes = MemoryUtil.memAlloc(source.length);
        fontBytes.put(source).flip();
        try (final MemoryStack stack = MemoryStack.stackPush()) {
            final PointerBuffer pointer = stack.mallocPointer(1);
            check(FT_New_Memory_Face(library, fontBytes, 0, pointer), "open " + filename);
            face = FT_Face.create(pointer.get(0));
        } catch (RuntimeException | Error failure) {
            MemoryUtil.memFree(fontBytes);
            throw failure;
        }

        try (final MemoryStack stack = MemoryStack.stackPush()) {
            check(FT_Select_Charmap(face, FT_ENCODING_UNICODE), "select the Unicode character map");
            emScale = 1f / Short.toUnsignedInt(face.units_per_EM());
            final IntBuffer glyphIndex = stack.mallocInt(1);
            long codepoint = FT_Get_First_Char(face, glyphIndex);
            while (glyphIndex.get(0) != 0) {
                glyphIndices.put((int) codepoint, glyphIndex.get(0));
                codepoint = FT_Get_Next_Char(face, codepoint, glyphIndex);
            }
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    @Override
    public Metrics metrics(int codepoint) {
        int index = glyphIndices.get(codepoint);
        return index == 0 ? null : glyphMetrics.computeIfAbsent(index, this::loadMetrics);
    }

    @Override
    public Metrics missing() {
        return glyphMetrics.computeIfAbsent(0, this::loadMetrics);
    }

    private Metrics loadMetrics(int index) {
        check(FT_Load_Glyph(face, index, FT_LOAD_NO_SCALE | FT_LOAD_NO_BITMAP), "measure glyph");
        final FT_Glyph_Metrics metrics = face.glyph().metrics();
        return new Metrics(index, metrics.horiAdvance() * emScale, metrics.horiBearingX() * emScale,
                -metrics.horiBearingY() * emScale, metrics.width() * emScale, metrics.height() * emScale);
    }

    @Override
    public float lineCenterToBaseline() {
        return (face.ascender() + face.descender()) * emScale * 0.5f;
    }

    @Override
    public Bitmap rasterize(int index, int emX, int emY, int shiftX, int shiftY) {
        if (emX != currentEmX || emY != currentEmY) {
            check(FT_Set_Char_Size(face, emX, emY, 72, 72), "set raster size");
            currentEmX = emX;
            currentEmY = emY;
        }
        check(FT_Load_Glyph(face, index, FT_LOAD_NO_HINTING | FT_LOAD_NO_BITMAP), "load glyph outline");
        final FT_GlyphSlot slot = face.glyph();
        FT_Outline_Translate(slot.outline(), shiftX, -shiftY);
        check(FT_Render_Glyph(slot, FT_RENDER_MODE_NORMAL), "rasterize grayscale glyph");

        final FT_Bitmap bitmap = slot.bitmap();
        int width = bitmap.width();
        int height = bitmap.rows();
        if (width == 0 || height == 0) return null;
        if (bitmap.pixel_mode() != FT_PIXEL_MODE_GRAY || Short.toUnsignedInt(bitmap.num_grays()) != 256) {
            throw new IllegalStateException("Expected 8-bit FreeType grayscale coverage");
        }

        int pitch = bitmap.pitch();
        return new Bitmap(width, height, slot.bitmap_left(), -slot.bitmap_top(),
                bitmap.buffer(Math.multiplyExact(Math.abs(pitch), height)), pitch);
    }

    @Override
    public void close() {
        FT_Done_Face(face);
        MemoryUtil.memFree(fontBytes);
    }

    static void check(int result, String operation) {
        if (result != 0) {
            throw new IllegalStateException("FreeType could not " + operation + " (error " + result + ")");
        }
    }
}
