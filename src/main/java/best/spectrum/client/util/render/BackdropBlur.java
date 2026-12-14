/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import best.spectrum.client.SpectrumClient;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

final class BackdropBlur implements AutoCloseable {
    private static final int DOWNSAMPLE = 4;
    private static final float SIGMA = 20;
    private static final BindGroupLayout BLUR_PARAMS = BindGroupLayout.builder()
            .withUniform("BlurParams", UniformType.UNIFORM_BUFFER).build();
    private static final RenderPipeline REDUCE = pipeline("click_gui_downsample").build();
    private static final RenderPipeline GAUSSIAN = pipeline("click_gui_gaussian").withBindGroupLayout(BLUR_PARAMS).build();

    private TextureTarget blurred;
    private TextureTarget horizontal;
    private TextureSetup backdropTexture;

    TextureSetup capture(RenderTarget source, float pixelDensity) {
        int width = Math.ceilDiv(source.width, DOWNSAMPLE);
        int height = Math.ceilDiv(source.height, DOWNSAMPLE);
        GpuFormat format = source.getColorTexture().getFormat();
        if (blurred == null || blurred.width != width || blurred.height != height
                || blurred.getColorTexture().getFormat() != format) {
            close();
            blurred = new TextureTarget(SpectrumClient.CAPITALIZED_MOD_ID + " ClickGUI backdrop",
                    width, height, format, null);
            horizontal = new TextureTarget(SpectrumClient.CAPITALIZED_MOD_ID + " ClickGUI blur scratch",
                    width, height, format, null);
            backdropTexture = TextureSetup.singleTexture(blurred.getColorTextureView(), linear());
        }

        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        float sigmaPixels = SIGMA * pixelDensity;
        // The downsample pass captures the finished main color target before the first mask is submitted.
        draw(encoder, () -> SpectrumClient.CAPITALIZED_MOD_ID + " backdrop capture", REDUCE,
                source.getColorTextureView(), blurred, null);
        draw(encoder, () -> SpectrumClient.CAPITALIZED_MOD_ID + " backdrop horizontal", GAUSSIAN,
                blurred.getColorTextureView(), horizontal,
                direction(encoder, 1f / width, 0, sigmaPixels * width / source.width));
        draw(encoder, () -> SpectrumClient.CAPITALIZED_MOD_ID + " backdrop vertical", GAUSSIAN,
                horizontal.getColorTextureView(), blurred,
                direction(encoder, 0, 1f / height, sigmaPixels * height / source.height));
        return backdropTexture;
    }

    private static GpuBufferSlice direction(CommandEncoder encoder, float stepX, float stepY, float sigma) {
        int alignment = RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            final ByteBuffer data = Std140Builder.onStack(stack, 16).putVec4(stepX, stepY, sigma, 0).get();
            return encoder.transientMemory().uploadGpu(data, alignment, GpuBuffer.USAGE_UNIFORM);
        }
    }

    private static void draw(CommandEncoder encoder, Supplier<String> label, RenderPipeline pipeline,
                             GpuTextureView source, RenderTarget output, GpuBufferSlice direction) {
        final RenderPassDescriptor.Builder descriptor =
                new RenderPassDescriptor.Builder(label, RenderPassLayouts.COLOR_ONLY);
        descriptor.withAttachmentDontLoad(output.getColorTextureView());
        try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            pass.setUniform("InSampler", source, linear());
            if (direction != null) {
                pass.setUniform("BlurParams", direction);
            }
            pass.draw(3, 1, 0, 0);
        }
    }

    private static RenderPipeline.Builder pipeline(String name) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("spectrum", "pipeline/" + name))
                .withVertexShader("core/screentriangle")
                .withFragmentShader(Identifier.fromNamespaceAndPath("spectrum", "core/" + name))
                .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
                .withColorTargetState(ColorTargetState.DEFAULT)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false);
    }

    private static GpuSampler linear() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    @Override
    public void close() {
        if (blurred != null) {
            blurred.destroyBuffers();
            blurred = null;
        }
        if (horizontal != null) {
            horizontal.destroyBuffers();
            horizontal = null;
        }
        backdropTexture = null;
    }
}
