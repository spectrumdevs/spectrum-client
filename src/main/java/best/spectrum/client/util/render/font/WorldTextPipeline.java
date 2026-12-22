/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.GlyphRenderTypes;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.TextRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.function.Function;

final class WorldTextPipeline extends RenderPipeline {
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("spectrum", "core/world_text");
    // UV1 carries the two halves of the outline ARGB value. UV2 retains Minecraft's packed light.
    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV2", GpuFormat.RG16_SINT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .build();

    private static final Function<OitStage, RenderPipeline> NORMAL = pipelines(TextRenderPipelineVariant.WORLD);
    private static final Function<OitStage, RenderPipeline> OFFSET = pipelines(TextRenderPipelineVariant.WORLD_POLYGON_OFFSET);
    private static final Function<OitStage, RenderPipeline> THROUGH = pipelines(TextRenderPipelineVariant.WORLD_SEE_THROUGH);

    // Keep the game's depth, blend, fog and transparency passes in sync with its regular world text.
    private WorldTextPipeline(RenderPipeline base) {
        super(Identifier.fromNamespaceAndPath("spectrum", base.getLocation().getPath()),
                Map.of(ShaderType.VERTEX, SHADER, ShaderType.FRAGMENT, SHADER),
                base.getShaderDefines(), base.getBindGroupLayouts(),
                base.getColorTargetStates().toArray(ColorTargetState[]::new),
                base.getDepthStencilState(), base.getPolygonMode(), base.isCull(),
                new VertexFormat[] {FORMAT}, base.getPrimitiveTopology(), base.pushConstantSize());
    }

    private static Function<OitStage, RenderPipeline> pipelines(TextRenderPipelineVariant variant) {
        final RenderPipeline normal = new WorldTextPipeline(RenderPipelines.text(new RenderPipelines.TextParameters(variant, null)));
        if (!variant.supportsOit()) return stage -> normal;

        final OitStage[] stages = OitStage.values();
        final RenderPipeline[] passes = new RenderPipeline[stages.length];
        for (final OitStage stage : stages) {
            passes[stage.ordinal()] = new WorldTextPipeline(RenderPipelines.text(new RenderPipelines.TextParameters(variant, stage)));
        }
        return stage -> stage == null ? normal : passes[stage.ordinal()];
    }

    static GlyphRenderTypes types(Identifier texture) {
        return new GlyphRenderTypes(type(texture, NORMAL), type(texture, THROUGH), type(texture, OFFSET),
                GuiPipeline.TEXT_GRAYSCALE);
    }

    private static RenderType type(Identifier texture, Function<OitStage, RenderPipeline> pipeline) {
        final RenderSetup.RenderSetupBuilder builder = RenderSetup.builder(pipeline)
                .withTexture("Sampler0", texture).useLightmap();
        if (pipeline == OFFSET) {
            builder.sortOnUpload();
        }
        return RenderType.create("spectrum_world_text", builder.createRenderSetup());
    }
}
