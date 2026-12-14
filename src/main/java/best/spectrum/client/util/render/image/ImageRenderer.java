/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.image;

import best.spectrum.client.SpectrumClient;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Draws one local or remote PNG, JPEG, or GIF. Call update once before submitting draws for the frame.
 * Use this renderer from the render thread and close it when its owner stops drawing the image.
 */
public final class ImageRenderer implements AutoCloseable {
    private static final long SOURCE_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    // A previous decoder or DNS lookup can still be finishing after its renderer is closed.
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),
            Thread.ofPlatform().daemon().name(SpectrumClient.CAPITALIZED_MOD_ID + " image loader").factory());

    private boolean closed;
    private String source = "";
    private long sourceChangedAt;
    private boolean shouldLoad;
    private Future<ImageData> pending;
    private ImageData image;
    private GpuTexture texture;
    private GpuTextureView view;
    private ByteBuffer pixels;
    private long playbackStartedAt;
    private int uploadedFrame = -1;
    private String failure;

    /**
     * Clears a previous source immediately, waits for input edits to settle, and advances GIF playback.
     * Returns whether the current source has a frame ready to draw.
     */
    public boolean update(String source) {
        if (closed) {
            throw new IllegalStateException("Image renderer is closed");
        }

        final String value = source.strip();
        final long now = System.nanoTime();
        if (!this.source.equals(value)) {
            this.source = value;
            sourceChangedAt = now;
            shouldLoad = !value.isEmpty();
            cancelLoad();
            releaseImage();
            failure = null;
        }

        if (shouldLoad && now - sourceChangedAt >= SOURCE_DELAY_NANOS) {
            pending = LOADER.submit(() -> ImageData.load(value));
            shouldLoad = false;
        }

        try {
            if (pending != null && pending.isDone()) {
                final Future<ImageData> completed = pending;
                pending = null;
                image = completed.get();
                createTexture();
                playbackStartedAt = now;
            }
            if (image == null) return false;

            final int frame = image.frameAt(TimeUnit.NANOSECONDS.toMillis(now - playbackStartedAt));
            if (frame != uploadedFrame) {
                upload(image.frames()[frame]);
                uploadedFrame = frame;
            }
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            fail(exception);
        } catch (ExecutionException exception) {
            fail(exception.getCause());
        } catch (RuntimeException exception) {
            fail(exception);
        }
        return false;
    }

    /** Submits the current frame to the GUI. Draws only when an image is ready. */
    public void draw(GuiGraphicsExtractor graphics, ScreenRectangle bounds) {
        if (view == null || bounds.width() <= 0 || bounds.height() <= 0) return;

        graphics.blit(view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR),
                bounds.left(), bounds.top(), bounds.right(), bounds.bottom(), 0, 1, 0, 1);
    }

    public int width() {
        return image == null ? 0 : image.width();
    }

    public int height() {
        return image == null ? 0 : image.height();
    }

    /** Returns and clears the last failure so the caller can decide where to display it. */
    public String takeFailure() {
        final String message = failure;
        failure = null;
        return message;
    }

    @Override
    public void close() {
        cancelLoad();
        closed = true;
        releaseImage();
        failure = null;
    }

    private void createTexture() {
        final GpuDevice device = RenderSystem.getDevice();
        final int maxSize = device.getDeviceInfo().limits().maxTextureSizeForFormat(GpuFormat.RGBA8_UNORM);
        if (image.width() > maxSize || image.height() > maxSize) {
            throw new IllegalArgumentException("Image exceeds the GPU's texture size limit");
        }

        texture = device.createTexture(SpectrumClient.CAPITALIZED_MOD_ID + " image",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, image.width(), image.height(), 1, 1);
        view = device.createTextureView(texture);
        pixels = MemoryUtil.memAlloc(image.width() * image.height() * Integer.BYTES).order(ByteOrder.BIG_ENDIAN);
    }

    private void upload(int[] colors) {
        pixels.clear();
        for (int argb : colors) {
            pixels.putInt(Integer.rotateLeft(argb, Byte.SIZE));
        }
        pixels.flip();

        RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, pixels,
                0, 0, 0, 0, image.width(), image.height());
    }

    private void fail(Throwable cause) {
        releaseImage();
        failure = cause.getMessage() == null ? cause.toString() : cause.getMessage();
    }

    private void cancelLoad() {
        if (pending != null) {
            pending.cancel(true);
            LOADER.purge();
            pending = null;
        }
    }

    private void releaseImage() {
        if (view != null) {
            view.close();
            view = null;
        }
        if (texture != null) {
            texture.close();
            texture = null;
        }
        MemoryUtil.memFree(pixels);
        pixels = null;
        image = null;
        uploadedFrame = -1;
    }
}
