/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageReader;
import javax.imageio.event.IIOReadUpdateListener;
import javax.imageio.stream.ImageInputStreamImpl;

final class ImageDecodeInput extends ImageInputStreamImpl implements IIOReadUpdateListener {
    private static final long DECODE_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(10);

    private final byte[] bytes;
    private final int length;
    private final long deadline;
    private int remainingGifRows;

    private ImageDecodeInput(byte[] bytes, int length, long deadline) {
        this.bytes = bytes;
        this.length = length;
        this.deadline = deadline;
    }

    static ImageDecodeInput open(byte[] bytes) throws IOException {
        final long deadline = System.nanoTime() + DECODE_TIMEOUT_NANOS;
        return new ImageDecodeInput(bytes, ImageHeaders.prepare(bytes, deadline), deadline);
    }

    static void checkTime(long deadline) throws IOException {
        ImageData.checkCancelled();
        if (System.nanoTime() - deadline >= 0) {
            throw new IOException("Image took too long to decode");
        }
    }

    void checkActive() throws IOException {
        checkTime(deadline);
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public int read() throws IOException {
        checkClosed();
        checkActive();
        bitOffset = 0;
        if (streamPos >= length) return -1;
        return Byte.toUnsignedInt(bytes[(int) streamPos++]);
    }

    @Override
    public int read(byte[] destination, int offset, int count) throws IOException {
        checkClosed();
        Objects.checkFromIndexSize(offset, count, destination.length);
        checkActive();
        bitOffset = 0;
        if (count == 0) return 0;
        if (streamPos >= length) return -1;

        final int available = Math.min(count, length - (int) streamPos);
        System.arraycopy(bytes, (int) streamPos, destination, offset, available);
        streamPos += available;
        return available;
    }

    BufferedImage readImage(ImageReader reader, int index, int gifRows) throws IOException {
        checkActive();
        remainingGifRows = gifRows;
        final BufferedImage frame = reader.read(index);
        checkActive();
        if (remainingGifRows > 0) {
            throw new IOException("Incomplete GIF frame");
        }
        return frame;
    }

    @Override
    public void imageUpdate(ImageReader reader, BufferedImage image, int x, int y, int width, int height,
                            int periodX, int periodY, int[] bands) {
        // The JDK GIF reader delivers one update after each complete raster row, including interlaced rows.
        // Stop as soon as the frame is full so excess LZW output cannot add work beyond its declared area.
        if (remainingGifRows > 0 && --remainingGifRows == 0) {
            reader.abort();
        } else if (Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0) {
            reader.abort();
        }
    }

    @Override
    public void passStarted(ImageReader reader, BufferedImage image, int pass, int minPass, int maxPass,
                            int minX, int minY, int periodX, int periodY, int[] bands) {}

    @Override
    public void passComplete(ImageReader reader, BufferedImage image) {}

    @Override
    public void thumbnailPassStarted(ImageReader reader, BufferedImage thumbnail, int pass, int minPass, int maxPass,
                                     int minX, int minY, int periodX, int periodY, int[] bands) {}

    @Override
    public void thumbnailUpdate(ImageReader reader, BufferedImage thumbnail, int x, int y, int width, int height,
                                int periodX, int periodY, int[] bands) {}

    @Override
    public void thumbnailPassComplete(ImageReader reader, BufferedImage thumbnail) {}
}
