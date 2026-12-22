/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import java.nio.ByteBuffer;

interface FontFace extends AutoCloseable {
    Metrics metrics(int codepoint);

    Metrics missing();

    float lineCenterToBaseline();

    // Both the em dimensions and the shifts are in 26.6 fixed-point pixels.
    Bitmap rasterize(int index, int emX, int emY, int shiftX, int shiftY);

    @Override
    void close();

    record Metrics(int index, float advance, float left, float top, float width, float height) {
    }

    // Offsets are measured right and down from the glyph origin. A face may reuse its bitmap on the next rasterization.
    record Bitmap(int width, int height, int left, int top, ByteBuffer coverage, int pitch) {
        int rowStart(int row) {
            return pitch < 0 ? (height - 1 - row) * -pitch : row * pitch;
        }
    }
}
