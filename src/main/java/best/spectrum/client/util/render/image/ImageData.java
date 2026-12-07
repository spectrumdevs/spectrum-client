/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.spi.IIORegistry;
import javax.imageio.spi.ImageReaderSpi;

record ImageData(int width, int height, int[][] frames, long[] frameEndTimes) {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_DIMENSION = 4096;
    private static final int MAX_CANVAS_PIXELS = 8 * 1024 * 1024;
    private static final long MAX_ANIMATION_PIXELS = 32L * 1024 * 1024;
    private static final int MAX_GIF_FRAMES = 1024;
    private static final int MAX_UPLOAD_PIXELS_PER_SECOND = 16 * 1024 * 1024;
    private static final int DEFAULT_FRAME_DELAY_MILLIS = 100;
    private static final int MINIMUM_FRAME_DELAY_MILLIS = 20;

    static ImageData load(String source) throws IOException {
        checkCancelled();
        if (ImageSource.isRemote(source)) {
            return decode(RemoteImage.read(ImageSource.remoteUri(source)));
        }
        try (InputStream stream = ImageSource.openLocal(source)) {
            return decode(readBytes(stream));
        }
    }

    int frameAt(long elapsedMillis) {
        final long time = Math.floorMod(elapsedMillis, frameEndTimes[frameEndTimes.length - 1]);
        final int index = Arrays.binarySearch(frameEndTimes, time + 1);
        return index >= 0 ? index : -index - 1;
    }

    private static byte[] readBytes(InputStream stream) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int count;
        while ((count = stream.read(buffer)) != -1) {
            checkCancelled();
            if (count > MAX_BYTES - bytes.size()) {
                throw new IOException("Image exceeds 16 MiB");
            }
            bytes.write(buffer, 0, count);
        }
        return bytes.toByteArray();
    }

    static ImageData decode(byte[] bytes) throws IOException {
        try (ImageDecodeInput input = ImageDecodeInput.open(bytes)) {
            final ImageReader reader = imageReader(input);
            try {
                reader.setInput(input, false, true);
                reader.addIIOReadUpdateListener(input);
                if (reader.getFormatName().equalsIgnoreCase("gif")) return decodeGif(reader, input);

                final int width = reader.getWidth(0);
                final int height = reader.getHeight(0);
                checkDimensions(width, height);
                final BufferedImage image = input.readImage(reader, 0, 0);
                return new ImageData(width, height,
                        new int[][] {pixels(image, input)}, new long[] {DEFAULT_FRAME_DELAY_MILLIS});
            } finally {
                reader.dispose();
            }
        }
    }

    private static ImageReader imageReader(ImageDecodeInput input) throws IOException {
        final Iterator<ImageReaderSpi> providers =
                IIORegistry.getDefaultInstance().getServiceProviders(ImageReaderSpi.class, false);
        while (providers.hasNext()) {
            final ImageReaderSpi provider = providers.next();
            if (provider.getClass().getModule() != ImageReader.class.getModule()) continue;

            final String format = provider.getFormatNames()[0];
            if ((format.equalsIgnoreCase("png") || format.equalsIgnoreCase("jpeg") || format.equalsIgnoreCase("gif"))
                    && provider.canDecodeInput(input)) {
                return provider.createReaderInstance();
            }
        }
        throw new IOException("Expected a PNG, JPEG, or GIF image");
    }

    private static ImageData decodeGif(ImageReader reader, ImageDecodeInput input) throws IOException {
        final IIOMetadataNode metadata =
                (IIOMetadataNode) reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
        final IIOMetadataNode screen = node(metadata, "LogicalScreenDescriptor");
        final int width = Integer.parseInt(screen.getAttribute("logicalScreenWidth"));
        final int height = Integer.parseInt(screen.getAttribute("logicalScreenHeight"));
        checkDimensions(width, height);

        final List<GifFrame> descriptions = gifFrames(reader, width, height, input);
        final int count = descriptions.size();
        final int minimumDelay = Math.max(MINIMUM_FRAME_DELAY_MILLIS,
                (int) Math.ceilDiv((long) width * height * 1000, MAX_UPLOAD_PIXELS_PER_SECOND));
        final BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[][] frames = new int[count][];
        final long[] frameEndTimes = new long[count];
        final Graphics2D graphics = canvas.createGraphics();
        try {
            long endTime = 0;
            for (int index = 0; index < count; index++) {
                input.checkActive();
                final GifFrame description = descriptions.get(index);
                final int[] previous = description.disposal().equals("restoreToPrevious")
                        ? pixels(canvas, input) : null;
                final BufferedImage frame = input.readImage(reader, index, description.height());
                graphics.drawImage(frame, description.x(), description.y(), null);
                frames[index] = pixels(canvas, input);
                endTime += Math.max(minimumDelay, description.delayMillis());
                frameEndTimes[index] = endTime;

                if (previous != null) {
                    canvas.setRGB(0, 0, width, height, previous, 0, width);
                } else if (description.disposal().equals("restoreToBackgroundColor")) {
                    graphics.setComposite(AlphaComposite.Clear);
                    graphics.fillRect(description.x(), description.y(), frame.getWidth(), frame.getHeight());
                    graphics.setComposite(AlphaComposite.SrcOver);
                }
            }
        } finally {
            graphics.dispose();
        }
        return new ImageData(width, height, frames, frameEndTimes);
    }

    private static List<GifFrame> gifFrames(ImageReader reader, int width, int height, ImageDecodeInput input)
            throws IOException {
        final List<GifFrame> frames = new ArrayList<>();
        for (int index = 0; ; index++) {
            input.checkActive();
            final IIOMetadata metadata;
            try {
                metadata = reader.getImageMetadata(index);
            } catch (IndexOutOfBoundsException end) {
                if (frames.isEmpty()) {
                    throw new IOException("GIF has no frames", end);
                }
                return frames;
            }
            if (index >= MAX_GIF_FRAMES) {
                throw new IOException("GIF exceeds " + MAX_GIF_FRAMES + " frames");
            }
            if ((index + 1L) * width * height > MAX_ANIMATION_PIXELS) {
                throw new IOException("Decoded animation exceeds 128 MiB");
            }

            final IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_gif_image_1.0");
            final IIOMetadataNode descriptor = node(root, "ImageDescriptor");
            final int x = Integer.parseInt(descriptor.getAttribute("imageLeftPosition"));
            final int y = Integer.parseInt(descriptor.getAttribute("imageTopPosition"));
            final int frameWidth = Integer.parseInt(descriptor.getAttribute("imageWidth"));
            final int frameHeight = Integer.parseInt(descriptor.getAttribute("imageHeight"));
            if (frameWidth <= 0 || frameHeight <= 0 || x < 0 || y < 0
                    || x > width - frameWidth || y > height - frameHeight) {
                throw new IOException("GIF frame exceeds canvas dimensions");
            }

            final IIOMetadataNode control = node(root, "GraphicControlExtension");
            final String disposal = control == null ? "" : control.getAttribute("disposalMethod");
            final int delay = control == null ? DEFAULT_FRAME_DELAY_MILLIS
                    : Integer.parseInt(control.getAttribute("delayTime")) * 10;
            frames.add(new GifFrame(x, y, frameHeight, disposal, delay));
        }
    }

    private record GifFrame(int x, int y, int height, String disposal, int delayMillis) {}

    static void checkDimensions(int width, int height) throws IOException {
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IOException("Image dimensions must be between 1 and " + MAX_DIMENSION + " pixels");
        }
        if ((long) width * height > MAX_CANVAS_PIXELS) {
            throw new IOException("Image exceeds " + MAX_CANVAS_PIXELS + " pixels");
        }
    }

    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("Image load cancelled");
        }
    }

    private static int[] pixels(BufferedImage image, ImageDecodeInput input) throws IOException {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] colors = new int[width * height];
        for (int row = 0; row < height; row++) {
            input.checkActive();
            image.getRGB(0, row, width, 1, colors, row * width, width);
        }
        return colors;
    }

    private static IIOMetadataNode node(IIOMetadataNode root, String name) {
        return (IIOMetadataNode) root.getElementsByTagName(name).item(0);
    }
}
