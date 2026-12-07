/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import java.io.IOException;
import java.nio.ByteBuffer;

final class ImageHeaders {
    private static final long PNG_SIGNATURE = 0x89504E470D0A1A0AL;
    private static final int PNG_IHDR = 0x49484452;
    private static final int PNG_PLTE = 0x504C5445;
    private static final int PNG_TRNS = 0x74524E53;
    private static final int PNG_IDAT = 0x49444154;
    private static final int PNG_IEND = 0x49454E44;
    private static final int MAX_PNG_DATA_CHUNKS = 65_536;
    private static final int MAX_JPEG_MARKERS = 4096;
    private static final int MAX_JPEG_APP2_BYTES = 4 * 1024 * 1024;
    private static final int MAX_JPEG_SCANS = 64;
    private static final long MAX_JPEG_SCAN_PIXELS = 128L * 1024 * 1024;

    private ImageHeaders() {
    }

    static int prepare(byte[] bytes, long deadline) throws IOException {
        ImageDecodeInput.checkTime(deadline);
        if (bytes.length > ImageData.MAX_BYTES) {
            throw new IOException("Image exceeds 16 MiB");
        }
        final ByteBuffer data = ByteBuffer.wrap(bytes);
        if (bytes.length >= Long.BYTES && data.getLong(0) == PNG_SIGNATURE) {
            return stripPngMetadata(bytes, data, deadline);
        }
        if (bytes.length >= 2 && Short.toUnsignedInt(data.getShort(0)) == 0xFFD8) {
            return jpegLength(bytes, data, deadline);
        }
        return bytes.length;
    }

    // ImageIO still reads optional metadata for indexed PNGs. Keep only the chunks used to draw pixels.
    private static int stripPngMetadata(byte[] bytes, ByteBuffer data, long deadline) throws IOException {
        if (bytes.length < 33 || data.getInt(8) != 13 || data.getInt(12) != PNG_IHDR) {
            throw new IOException("Invalid PNG header");
        }
        ImageData.checkDimensions(data.getInt(16), data.getInt(20));

        final int colorType = bytes[25];
        int paletteEntries = 0;
        boolean hasTransparency = false;
        int dataChunks = 0;
        int write = 33;
        for (int offset = write; offset <= bytes.length - 12;) {
            ImageDecodeInput.checkTime(deadline);
            final int length = data.getInt(offset);
            if (length < 0 || length > bytes.length - offset - 12) {
                throw new IOException("Invalid PNG chunk length");
            }
            final int end = offset + length + 12;
            final int type = data.getInt(offset + 4);
            switch (type) {
                case PNG_PLTE -> {
                    if (paletteEntries != 0 || dataChunks != 0 || colorType == 0 || colorType == 4
                            || length == 0 || length > 256 * 3 || length % 3 != 0) {
                        throw new IOException("Invalid PNG palette");
                    }
                    paletteEntries = length / 3;
                }
                case PNG_TRNS -> {
                    final boolean validLength = switch (colorType) {
                        case 0 -> length == 2;
                        case 2 -> length == 6;
                        case 3 -> length > 0 && length <= paletteEntries;
                        default -> false;
                    };
                    if (hasTransparency || dataChunks != 0 || !validLength) {
                        throw new IOException("Invalid PNG transparency");
                    }
                    hasTransparency = true;
                }
                case PNG_IDAT -> {
                    if (++dataChunks > MAX_PNG_DATA_CHUNKS || (colorType == 3 && paletteEntries == 0)) {
                        throw new IOException("Invalid PNG image data");
                    }
                }
                case PNG_IEND -> {
                    if (length != 0 || dataChunks == 0) {
                        throw new IOException("Invalid PNG end chunk");
                    }
                }
                default -> {
                    // A lowercase first letter identifies an ancillary chunk in PNG.
                    if ((bytes[offset + 4] & 0x20) == 0) {
                        throw new IOException("Unsupported critical PNG chunk");
                    }
                    offset = end;
                    continue;
                }
            }
            if (write != offset) {
                System.arraycopy(bytes, offset, bytes, write, end - offset);
            }
            write += end - offset;
            if (type == PNG_IEND) return write;
            offset = end;
        }
        throw new IOException("Incomplete PNG image");
    }

    // The JDK JPEG reader saves APP2 markers even with metadata disabled. Progressive scans revisit the canvas.
    private static int jpegLength(byte[] bytes, ByteBuffer data, long deadline) throws IOException {
        int markers = 0;
        int app2Bytes = 0;
        long canvasPixels = 0;
        int scans = 0;
        boolean inScan = false;
        int offset = 2;
        while (offset < bytes.length) {
            ImageDecodeInput.checkTime(deadline);
            if (inScan) {
                while (offset < bytes.length && bytes[offset] != (byte) 0xFF) {
                    offset++;
                }
            }
            if (offset >= bytes.length || bytes[offset] != (byte) 0xFF) {
                throw new IOException("Missing JPEG marker");
            }
            do {
                offset++;
            } while (offset < bytes.length && bytes[offset] == (byte) 0xFF);
            if (offset >= bytes.length) break;

            final int marker = Byte.toUnsignedInt(bytes[offset++]);
            // Escaped FF bytes and restart markers belong to the entropy-coded data, including progressive scans.
            if (inScan && (marker == 0 || (marker >= 0xD0 && marker <= 0xD7))) continue;
            inScan = false;
            if (++markers > MAX_JPEG_MARKERS) {
                throw new IOException("JPEG exceeds " + MAX_JPEG_MARKERS + " markers");
            }
            if (marker == 0xD9 && scans > 0) return offset;
            if (marker == 0x01) continue;
            if (marker == 0 || (marker >= 0xD0 && marker <= 0xD9) || offset > bytes.length - 2) {
                throw new IOException("Invalid JPEG marker");
            }
            final int length = Short.toUnsignedInt(data.getShort(offset));
            if (length < 2 || length > bytes.length - offset) {
                throw new IOException("Invalid JPEG segment length");
            }

            if (marker == 0xE2) {
                app2Bytes += length;
                if (app2Bytes > MAX_JPEG_APP2_BYTES) {
                    throw new IOException("JPEG APP2 metadata exceeds 4 MiB");
                }
            } else if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                if (canvasPixels != 0 || length < 8) {
                    throw new IOException("Invalid JPEG frame header");
                }
                final int components = Byte.toUnsignedInt(bytes[offset + 7]);
                if (components < 1 || components > 4 || length != 8 + components * 3) {
                    throw new IOException("Invalid JPEG frame components");
                }
                final int height = Short.toUnsignedInt(data.getShort(offset + 3));
                final int width = Short.toUnsignedInt(data.getShort(offset + 5));
                ImageData.checkDimensions(width, height);
                canvasPixels = (long) width * height;
            } else if (marker == 0xDA) {
                if (canvasPixels == 0 || length < 6) {
                    throw new IOException("Invalid JPEG scan header");
                }
                final int components = Byte.toUnsignedInt(bytes[offset + 2]);
                if (components < 1 || components > 4 || length != 6 + components * 2) {
                    throw new IOException("Invalid JPEG scan components");
                }
                if (++scans > MAX_JPEG_SCANS || scans * canvasPixels > MAX_JPEG_SCAN_PIXELS) {
                    throw new IOException("JPEG exceeds the scan budget");
                }
                inScan = true;
            }
            offset += length;
        }
        throw new IOException("Incomplete JPEG image");
    }
}
