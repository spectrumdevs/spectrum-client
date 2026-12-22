/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.List;

final class MinecraftFont {
    private final FontRenderer renderer;
    private final Int2ObjectOpenHashMap<Glyph> glyphs = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<Glyph> boldGlyphs = new Int2ObjectOpenHashMap<>();
    private final float size;
    private final FontRenderer.Weight normalWeight;
    private float offsetX;
    private float offsetY;

    MinecraftFont(FontRenderer renderer, float size, FontRenderer.Weight normalWeight) {
        this.renderer = renderer;
        this.size = size;
        this.normalWeight = normalWeight;
    }

    boolean matches(float size) {
        return this.size == size;
    }

    void setOffset(float x, float y) {
        offsetX = x;
        offsetY = y;
    }

    BakedGlyph glyph(int codepoint, boolean bold) {
        final Int2ObjectOpenHashMap<Glyph> cache = bold ? boldGlyphs : glyphs;
        final Glyph cached = cache.get(codepoint);
        if (cached != null) return cached;
        if (Character.isISOControl(codepoint) || Character.getType(codepoint) == Character.PRIVATE_USE) return null;
        final FontFace face = renderer.face(bold ? FontRenderer.Weight.BOLD : normalWeight);
        final FontFace.Metrics metrics = face.metrics(codepoint);
        if (metrics == null) return null;

        final Glyph glyph = new Glyph(face, metrics);
        cache.put(codepoint, glyph);
        return glyph;
    }

    // The final pose is only known when Minecraft visits the prepared text. Leave layout in GUI units.
    static Font.GlyphVisitor visitor(Font.GlyphVisitor vanilla, GuiTextRenderState text, GuiRenderState state,
                                     boolean physicalPixels) {
        return new Font.GlyphVisitor() {
            private MinecraftFont font;
            private GlyphRaster raster;
            private GlyphAtlas.Page page;
            private List<GlyphRaster.Quad> quads;

            @Override
            public void acceptRenderable(TextRenderable item) {
                if (!(item instanceof Placed placed)) {
                    page = null;
                    vanilla.acceptRenderable(item);
                    return;
                }

                // The text may have been extracted with a scoped HUD font that is no longer active.
                final MinecraftFont owner = placed.font();
                if (font != owner) {
                    font = owner;
                    raster = new GlyphRaster(owner.renderer.atlas, text.pose, owner.size,
                            physicalPixels, owner.normalWeight == FontRenderer.Weight.REGULAR);
                    page = null;
                }

                final Glyph glyph = placed.glyph;
                final GlyphRaster.Quad quad = raster.quad(glyph.face, glyph.metrics, glyph.lastMask, placed.x,
                        placed.y + GlyphProvider.BASELINE, placed.color, placed.shadow, placed.shadowOffset,
                        placed.style.isItalic());
                if (quad == null) {
                    // Even when every atlas page is pinned for this frame, the world glyph is still drawable.
                    page = null;
                    vanilla.acceptRenderable(placed);
                    return;
                }
                glyph.lastMask = quad.glyph();
                if (page != quad.glyph().page()) {
                    page = quad.glyph().page();
                    quads = new ArrayList<>();
                    state.addGlyphToCurrentLayer(new GlyphRaster.Mesh(page.textureSetup(), text.pose, quads,
                            text.scissor, null));
                }
                quads.add(quad);
            }
        };
    }

    void outlined(Font font, TextFeatureRenderer.GlyphRenderer target, TextFeatureRenderer.Content.Text text) {
        final Font.PreparedText run = font.prepareText(text.string(), text.x(), text.y(), text.color(), false, false, 0);
        // Keep Minecraft's sprite and resource-pack glyphs in mixed lines. Only these need its eight offsets.
        final class Outline implements Font.GlyphVisitor {
            private boolean needsFallback;

            @Override
            public void acceptGlyph(TextRenderable.Styled item) {
                if (item instanceof Placed placed) {
                    placed.outline = text.outlineColor();
                } else {
                    needsFallback = true;
                }
            }
        }
        final Outline outline = new Outline();
        run.visit(outline);
        if (outline.needsFallback) {
            target.displayMode = Font.DisplayMode.NORMAL;
            font.prepare8xTextOutline(text.string(), text.x(), text.y(), text.outlineColor()).visit(new Font.GlyphVisitor() {
                @Override
                public void acceptRenderable(TextRenderable item) {
                    if (!(item instanceof Placed)) {
                        target.acceptRenderable(item);
                    }
                }
            });
            target.displayMode = Font.DisplayMode.POLYGON_OFFSET;
        }
        run.visit(target);
    }

    private final class Glyph implements BakedGlyph, GlyphInfo {
        private final FontFace face;
        private final FontFace.Metrics metrics;
        private GlyphAtlas.Glyph lastMask;
        private WorldGlyphAtlas.Glyph baked;
        private BakedGlyph fallback;

        private Glyph(FontFace face, FontFace.Metrics metrics) {
            this.face = face;
            this.metrics = metrics;
        }

        @Override
        public GlyphInfo info() {
            return this;
        }

        @Override
        public float getAdvance() {
            return metrics.advance() * size;
        }

        @Override
        public float getBoldOffset() {
            return 0;
        }

        @Override
        public TextRenderable.Styled createGlyph(float x, float y, int color, int shadow, Style style,
                                                 float boldOffset, float shadowOffset) {
            if (metrics.width() <= 0 || metrics.height() <= 0) return null;
            return new Placed(this, x + offsetX, y + offsetY, color, shadow, style, shadowOffset);
        }

        private WorldGlyphAtlas.Glyph world() {
            if (fallback == null) {
                baked = renderer.worldAtlas().get(face, metrics, size, baked);
                if (baked == null) {
                    fallback = Minecraft.getInstance().font.getGlyphSource(FontDescription.DEFAULT).getGlyph(0xfffd);
                }
            }
            return baked;
        }
    }

    private final class Placed implements TextRenderable.Styled {
        private final Glyph glyph;
        private final float x;
        private final float y;
        private final int color;
        private final int shadow;
        private final Style style;
        private final float shadowOffset;
        private int outline;

        private Placed(Glyph glyph, float x, float y, int color, int shadow, Style style, float shadowOffset) {
            this.glyph = glyph;
            this.x = x;
            this.y = y;
            this.color = color;
            this.shadow = shadow;
            this.style = style;
            this.shadowOffset = shadow == 0 ? 0 : shadowOffset;
        }

        private MinecraftFont font() {
            return MinecraftFont.this;
        }

        @Override
        public Style style() {
            return style;
        }

        @Override
        public float activeRight() {
            return x + glyph.getAdvance();
        }

        @Override
        public float left() {
            return x + glyph.metrics.left() * size + (style.isItalic() ? 1 - (bottom() - y - shadowOffset) * 0.25f : 0);
        }

        @Override
        public float top() {
            return y + GlyphProvider.BASELINE + glyph.metrics.top() * size;
        }

        @Override
        public float right() {
            return x + (glyph.metrics.left() + glyph.metrics.width()) * size + shadowOffset
                    + (style.isItalic() ? 1 - (top() - y) * 0.25f : 0);
        }

        @Override
        public float bottom() {
            return top() + glyph.metrics.height() * size + shadowOffset;
        }

        private TextRenderable.Styled missing() {
            return glyph.fallback.createGlyph(x, y, color, shadow, style, 0, shadowOffset);
        }

        @Override
        public void render(Matrix4fc pose, VertexConsumer vertices, int light, boolean gui) {
            final WorldGlyphAtlas.Glyph mask = glyph.world();
            if (mask == null) {
                missing().render(pose, vertices, light, gui);
                return;
            }
            if (shadow != 0) {
                mask.draw(pose, vertices, x + shadowOffset, y + shadowOffset, 0, style.isItalic(),
                        shadow, 0, light, gui);
            }
            mask.draw(pose, vertices, x, y, shadow != 0 && !gui ? 0.03f : 0, style.isItalic(),
                    color, outline, light, gui);
        }

        @Override
        public RenderType renderType(Font.DisplayMode mode) {
            final WorldGlyphAtlas.Glyph mask = glyph.world();
            return mask == null ? missing().renderType(mode) : mask.page().types.select(mode);
        }

        @Override
        public GpuTextureView textureView() {
            final WorldGlyphAtlas.Glyph mask = glyph.world();
            return mask == null ? missing().textureView() : mask.page().resources.textureView();
        }

        @Override
        public GuiPipeline guiPipeline() {
            return glyph.world() == null ? missing().guiPipeline() : GuiPipeline.TEXT_GRAYSCALE;
        }
    }
}
