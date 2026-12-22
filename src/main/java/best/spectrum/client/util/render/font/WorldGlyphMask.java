/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Builds narrow distance fields for the ink and its outer contour from the same antialiased glyph. */
final class WorldGlyphMask {
    static final int RADIUS = 6;
    // world_text.fsh recovers the signed distance from a three-texel ramp in each channel.
    private static final float RANGE = 1.5f;
    private static final float STROKE = 4;
    private byte[] coverage = new byte[0];
    private float[] distances = new float[0];

    void write(FontFace.Bitmap bitmap, int border, int width, int height, ByteBuffer out) {
        final int count = width * height;
        if (coverage.length < count) {
            coverage = new byte[count];
            distances = new float[count];
        } else {
            Arrays.fill(coverage, 0, count, (byte) 0);
        }
        Arrays.fill(distances, 0, count, (float) (RADIUS * RADIUS));
        for (int y = 0; y < bitmap.height(); y++) {
            bitmap.coverage().get(bitmap.rowStart(y), coverage, (border + y) * width + border, bitmap.width());
        }

        // Locate the subpixel contour from the local coverage gradient. Only pixels close
        // to an edge need a distance, even for a large glyph with a solid interior.
        for (int y = border; y < border + bitmap.height(); y++) {
            for (int x = border; x < border + bitmap.width(); x++) {
                final int i = y * width + x;
                final int alpha = sample(i);
                if (alpha == 0) continue;
                if (alpha == 255 && sample(i - width) != 0 && sample(i + width) != 0
                        && sample(i - 1) != 0 && sample(i + 1) != 0) continue;
                final int a = sample(i - width - 1) - sample(i + width + 1);
                final int b = sample(i + width - 1) - sample(i - width + 1);
                final int dx = a + b + 2 * (sample(i - 1) - sample(i + 1));
                final int dy = a - b + 2 * (sample(i - width) - sample(i + width));
                final float length = (float) Math.sqrt(dx * dx + dy * dy);
                if (length == 0) continue;
                extend(i, width, dx / length, dy / length, alpha);
            }
        }
        for (int i = 0; i < count; i++) {
            final float distance = (float) Math.sqrt(distances[i]) * (sample(i) >= 128 ? 1 : -1);
            out.put(i * 2, encode(distance));
            out.put(i * 2 + 1, encode(distance + STROKE));
        }
    }

    private int sample(int index) {
        return coverage[index] & 255;
    }

    // Invert the area of a pixel cut by the edge. That area is triangular near a corner
    // and trapezoidal across the middle. This keeps diagonal edges in the right place.
    private static float edgeOffset(float nx, float ny, int alpha) {
        final float major = Math.max(Math.abs(nx), Math.abs(ny));
        final float minor = Math.min(Math.abs(nx), Math.abs(ny));
        final float area = Math.min(alpha, 255 - alpha) / 255f;
        final float distance = 2 * major * area < minor
                ? (major + minor) * 0.5f - (float) Math.sqrt(2 * major * minor * area)
                : (0.5f - area) * major;
        return alpha < 128 ? -distance : distance;
    }

    private void extend(int center, int width, float nx, float ny, int alpha) {
        // Clip the tangent to the source pixel. Extending it farther rounds off corners
        // and treating it as a point leaves scallops between adjacent samples.
        final float edge = edgeOffset(nx, ny, alpha);
        float start = -0.5f;
        float end = 0.5f;
        if (nx != 0 && ny != 0) {
            final float tx = edge * nx / ny;
            final float ty = -edge * ny / nx;
            final float rx = 0.5f / Math.abs(ny);
            final float ry = 0.5f / Math.abs(nx);
            start = Math.max(tx - rx, ty - ry);
            end = Math.min(tx + rx, ty + ry);
        }
        final float half = (end - start) * 0.5f;
        for (int row = -RADIUS; row <= RADIUS; row++) {
            final float normal = row * ny - edge;
            final float tangent = row * nx - (start + end) * 0.5f;
            final int offset = center + row * width;
            for (int column = -RADIUS; column <= RADIUS; column++) {
                final float dx = column * nx + normal;
                final float dy = Math.max(0, Math.abs(tangent - column * ny) - half);
                final int i = offset + column;
                distances[i] = Math.min(distances[i], dx * dx + dy * dy);
            }
        }
    }

    private static byte encode(float distance) {
        return (byte) Math.clamp(Math.round(127.5f + distance * (127.5f / RANGE)), 0, 255);
    }

    static void downsample(ByteBuffer pixels, int width, int height) {
        int target = 0;
        final int stride = width * 2;
        for (int y = 0; y < height; y += 2) {
            for (int x = 0; x < width; x += 2) {
                for (int channel = 0; channel < 2; channel++) {
                    final int i = y * stride + x * 2 + channel;
                    final int sum = (pixels.get(i) & 255) + (pixels.get(i + 2) & 255)
                            + (pixels.get(i + stride) & 255) + (pixels.get(i + stride + 2) & 255);
                    pixels.put(target++, (byte) ((sum + 2) >> 2));
                }
            }
        }
    }
}
