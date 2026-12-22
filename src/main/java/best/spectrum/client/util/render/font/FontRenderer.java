/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render.font;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.pipeline.variant.GuiRenderPipelineVariant;
import net.minecraft.client.renderer.state.WindowRenderState;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix3x2f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Supplier;

import static org.lwjgl.util.freetype.FreeType.FT_Done_FreeType;
import static org.lwjgl.util.freetype.FreeType.FT_Init_FreeType;

public final class FontRenderer {
    public static final Weight HUD_WEIGHT = Weight.MEDIUM;
    static final GuiPipeline PIPELINE = GuiPipeline.of(() -> RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("spectrum", "pipeline/gui_glyph"))
            .withVertexShader("core/position_tex_color")
            .withFragmentShader(Identifier.fromNamespaceAndPath("spectrum", "core/gui_glyph_coverage"))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(GuiRenderPipelineVariant.DEFAULT.colorTargetState())
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(false)
            .build());
    private static FontRenderer instance;
    private static String family = SystemFonts.BUNDLED;
    private static float fontScale = 1;
    private static int revision;
    private static MinecraftFont gameFont;
    private static boolean gameFontEnabled;
    private static MinecraftFont hudTextFont;
    private static MinecraftFont scopedFont;
    private static boolean scopedFontUsed;

    private final long library;
    private final EnumMap<Weight, FontFace> faces = new EnumMap<>(Weight.class);
    final GlyphAtlas atlas = new GlyphAtlas();
    private WorldGlyphAtlas worldAtlas;

    private FontRenderer() {
        try (final MemoryStack stack = MemoryStack.stackPush()) {
            final PointerBuffer pointer = stack.mallocPointer(1);
            FreeTypeFace.check(FT_Init_FreeType(pointer), "initialize");
            library = pointer.get(0);
        }
    }

    // Both weights can fall back to world glyphs. Share the page cache and its registered texture IDs.
    WorldGlyphAtlas worldAtlas() {
        if (worldAtlas == null) {
            worldAtlas = new WorldGlyphAtlas(Minecraft.getInstance().getTextureManager(), atlas);
        }
        return worldAtlas;
    }

    public enum Weight {
        REGULAR(400), MEDIUM(500), BOLD(700);

        private final String filename;

        Weight(int cssWeight) {
            filename = "ibm-plex-mono-latin-" + cssWeight + "-normal.ttf";
        }
    }

    public record InkBounds(float left, float top, float right, float bottom) {
        public float width() {
            return right - left;
        }

        public float height() {
            return bottom - top;
        }
    }

    public static int revision() {
        return revision;
    }

    public static float scaledSize(float size) {
        return size * fontScale;
    }

    public static int extraLineHeight(int lineHeight) {
        return gameFontEnabled ? Math.max(0, Math.round(scaledSize(lineHeight)) - lineHeight) : 0;
    }

    public static void flushGlyphs() {
        if (instance != null) {
            instance.atlas.flush();
        }
    }

    // Swap faces before extraction so every text run in this frame uses the same metrics and live textures.
    public static void beginFrame(Minecraft client, String selectedFamily, boolean everywhere, float scale,
                                  float offsetX, float offsetY) {
        scopedFontUsed = false;
        final boolean wasEnabled = gameFontEnabled;
        final boolean changedFamily = !family.equals(selectedFamily);
        if (changedFamily) {
            close();
            family = selectedFamily;
        } else if (instance != null) {
            instance.atlas.beginFrame();
            if (instance.worldAtlas != null) {
                instance.worldAtlas.beginFrame();
            }
        }
        if (changedFamily || scale != fontScale) {
            fontScale = scale;
            revision++;
        }

        final float size = scaledSize(MinecraftGlyphs.LINE_HEIGHT);
        final boolean rebuild = gameFont != null && !gameFont.matches(size);
        if (rebuild || (wasEnabled && !everywhere)) {
            closeGameFont();
        }
        gameFontEnabled = everywhere;
        final boolean createGameFont = everywhere && gameFont == null;
        if (createGameFont) {
            gameFont = new MinecraftFont(font(), size, Weight.REGULAR);
        }
        if (createGameFont || everywhere != wasEnabled) {
            client.gui.hud.getChat().rescaleChat();
            // Text displays cache wrapping and background width until their entity data changes.
            if (client.level != null) {
                for (final Entity entity : client.level.entitiesForRendering()) {
                    if (entity instanceof Display.TextDisplay display) {
                        display.clientDisplayCache = null;
                    }
                }
            }
        }
        if (gameFont != null) {
            gameFont.setOffset(everywhere ? offsetX : 0, everywhere ? offsetY : 0);
        }
    }

    public static void withHudFont(Runnable action) {
        if (!RenderSystem.isOnRenderThread()) {
            action.run();
            return;
        }
        if (gameFont == null) {
            gameFont = new MinecraftFont(font(), scaledSize(MinecraftGlyphs.LINE_HEIGHT), Weight.REGULAR);
        }
        withFont(gameFont, () -> {
            action.run();
            return null;
        });
    }

    // HUD design coordinates apply the text scale through the pose, including vanilla fallback glyphs.
    public static <T> T withHudTextFont(Supplier<T> action) {
        if (!RenderSystem.isOnRenderThread()) return action.get();
        if (hudTextFont == null) {
            hudTextFont = new MinecraftFont(font(), MinecraftGlyphs.LINE_HEIGHT, HUD_WEIGHT);
        }
        return withFont(hudTextFont, action);
    }

    private static <T> T withFont(MinecraftFont font, Supplier<T> action) {
        scopedFontUsed = true;
        final MinecraftFont previous = scopedFont;
        scopedFont = font;
        try {
            return action.get();
        } finally {
            scopedFont = previous;
        }
    }

    public static BakedGlyph gameGlyph(int codepoint, boolean bold) {
        final MinecraftFont active = scopedFont != null ? scopedFont : gameFontEnabled ? gameFont : null;
        if (active == null || !RenderSystem.isOnRenderThread() || invisibleFormat(codepoint)) return null;
        return active.glyph(codepoint, bold);
    }

    public static boolean drawOutlined(Font font, TextFeatureRenderer.GlyphRenderer target,
                                        TextFeatureRenderer.Content.Text text) {
        if (!gameFontEnabled || gameFont == null) return false;
        gameFont.outlined(font, target, text);
        return true;
    }

    public static Font.GlyphVisitor guiVisitor(Font.GlyphVisitor vanilla, GuiTextRenderState text, GuiRenderState state,
                                               boolean physicalPixels) {
        return !gameFontEnabled && !scopedFontUsed ? vanilla
                : MinecraftFont.visitor(vanilla, text, state, physicalPixels);
    }

    public static float width(String text, float size, Weight weight) {
        return width(text, size, weight, 0);
    }

    public static float width(String text, float size, Weight weight, float letterSpacing) {
        if (text.isEmpty() || !validSize(size)) {
            return 0;
        }

        FontFace face = font().face(weight);
        float advance = 0;
        int count = 0;
        for (int i = 0; i < text.length();) {
            int codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint);
            if (invisibleFormat(codepoint)) {
                continue;
            }
            FontFace.Metrics glyph = face.metrics(codepoint);
            if (glyph != null) {
                advance += glyph.advance();
            } else {
                final BakedGlyph fallback = MinecraftGlyphs.find(codepoint);
                advance += fallback == null ? face.missing().advance()
                        : MinecraftGlyphs.advance(fallback, weight == Weight.BOLD);
            }
            count++;
        }
        return advance * scaledSize(size) + Math.max(0, count - 1) * letterSpacing;
    }

    public static float baseline(float size, Weight weight, float lineHeight) {
        return lineHeight * 0.5f + font().face(weight).lineCenterToBaseline() * scaledSize(size);
    }

    public static InkBounds inkBounds(String text, float size, Weight weight) {
        return inkBounds(text, size, weight, 0);
    }

    public static InkBounds inkBounds(String text, float logicalSize, Weight weight, float letterSpacing) {
        final float size = scaledSize(logicalSize);
        if (text.isEmpty() || !validSize(size)) {
            return new InkBounds(0, 0, 0, 0);
        }

        FontFace face = font().face(weight);
        float advance = 0;
        final Bounds bounds = new Bounds();
        int count = 0;
        for (int i = 0; i < text.length();) {
            int codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint);
            if (invisibleFormat(codepoint)) {
                continue;
            }
            FontFace.Metrics glyph = face.metrics(codepoint);
            float penX = advance * size + count++ * letterSpacing;
            if (glyph == null) {
                final BakedGlyph fallback = MinecraftGlyphs.find(codepoint);
                if (fallback != null) {
                    final TextRenderable visible = MinecraftGlyphs.renderable(fallback, weight == Weight.BOLD, 0xFFFFFFFF);
                    if (visible != null) {
                        float scale = MinecraftGlyphs.logicalScale(size);
                        bounds.include(penX + visible.left() * scale, visible.top() * scale,
                                penX + visible.right() * scale, visible.bottom() * scale);
                    }
                    advance += MinecraftGlyphs.advance(fallback, weight == Weight.BOLD);
                    continue;
                }
                glyph = face.missing();
            }
            if (glyph.width() > 0 && glyph.height() > 0) {
                bounds.include(penX + glyph.left() * size, glyph.top() * size,
                        penX + (glyph.left() + glyph.width()) * size, (glyph.top() + glyph.height()) * size);
            }
            advance += glyph.advance();
        }
        return bounds.left <= bounds.right ? new InkBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                : new InkBounds(0, 0, 0, 0);
    }

    public static void draw(GuiGraphicsExtractor graphics, String text, float x, float baselineY, float size,
                            Weight weight, int argb) {
        draw(graphics, text, x, baselineY, size, weight, argb, 0);
    }

    public static void draw(GuiGraphicsExtractor graphics, String text, float x, float baselineY, float logicalSize,
                            Weight weight, int argb, float letterSpacing) {
        final float size = scaledSize(logicalSize);
        if ((argb >>> 24) == 0 || text.isEmpty() || !validSize(size) || !Float.isFinite(x)
                || !Float.isFinite(baselineY) || !Float.isFinite(letterSpacing)) {
            return;
        }

        final Matrix3x2f pose = new Matrix3x2f(graphics.pose());
        final WindowRenderState window = Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState;
        final int guiWidth = graphics.guiWidth();
        final int guiHeight = graphics.guiHeight();
        // The secondary GUI exposes the framebuffer extent. Vanilla divides that extent by GUI scale.
        final boolean physicalPixels = guiWidth == window.width && guiHeight == window.height;
        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle viewport = new ScreenRectangle(0, 0, guiWidth, guiHeight);
        ScreenRectangle clip = scissor == null ? viewport : viewport.intersection(scissor);
        if (clip == null) {
            return;
        }

        FontRenderer font = font();
        FontFace face = font.face(weight);
        final GlyphRaster raster = new GlyphRaster(font.atlas, pose, size, physicalPixels, false);
        Batch batch = null;
        float advance = 0;
        int count = 0;
        for (int i = 0; i < text.length();) {
            int codepoint = text.codePointAt(i);
            i += Character.charCount(codepoint);
            if (invisibleFormat(codepoint)) {
                continue;
            }
            FontFace.Metrics metrics = face.metrics(codepoint);
            float penX = x + advance * size + count++ * letterSpacing;
            if (metrics == null) {
                final BakedGlyph fallback = MinecraftGlyphs.find(codepoint);
                if (fallback != null) {
                    final TextRenderable visible = MinecraftGlyphs.renderable(fallback, weight == Weight.BOLD, argb);
                    if (visible != null) {
                        if (batch != null) {
                            batch.submit(graphics, pose, scissor, clip);
                            batch = null;
                        }
                        float scale = MinecraftGlyphs.logicalScale(size);
                        final Matrix3x2f glyphPose = new Matrix3x2f(pose).translate(penX, baselineY).scale(scale);
                        submitMinecraftGlyph(graphics, glyphPose, visible, scissor, clip);
                    }
                    advance += MinecraftGlyphs.advance(fallback, weight == Weight.BOLD);
                    continue;
                }
                metrics = face.missing();
            }
            if (metrics.width() > 0 && metrics.height() > 0
                    && visible(metrics, penX, baselineY, size, pose, clip, raster.pixelX, raster.pixelY)) {
                final GlyphRaster.Quad quad = raster.quad(face, metrics, null, penX, baselineY, argb, 0, 0, false);
                if (quad != null) {
                    if (batch == null || batch.page != quad.glyph().page()) {
                        if (batch != null) {
                            batch.submit(graphics, pose, scissor, clip);
                        }
                        batch = new Batch(quad.glyph().page());
                    }
                    batch.add(quad, pose);
                }
            }
            advance += metrics.advance();
        }
        if (batch != null) {
            batch.submit(graphics, pose, scissor, clip);
        }
    }

    private static void submitMinecraftGlyph(GuiGraphicsExtractor graphics, Matrix3x2f glyphPose,
                                             TextRenderable renderable, ScreenRectangle scissor,
                                             ScreenRectangle clip) {
        final Bounds glyphBounds = new Bounds();
        glyphBounds.includeTransformed(renderable.left(), renderable.top(), renderable.right() - renderable.left(),
                renderable.bottom() - renderable.top(), glyphPose);
        ScreenRectangle bounds = glyphBounds.clip(clip);
        if (bounds != null) {
            final GlyphRenderState glyph = new GlyphRenderState(glyphPose, renderable, scissor);
            graphics.guiRenderState.addGuiElement(new MinecraftGlyphs.BoundedGlyph(glyph, bounds));
        }
    }

    private static void closeGameFont() {
        gameFont = null;
        if (instance != null && instance.worldAtlas != null) {
            instance.worldAtlas.close();
            instance.worldAtlas = null;
        }
    }

    public static void close() {
        closeGameFont();
        gameFontEnabled = false;
        hudTextFont = null;
        if (instance != null) {
            instance.atlas.close();
            instance.faces.values().forEach(FontFace::close);
            FT_Done_FreeType(instance.library);
            instance = null;
        }
    }

    private static FontRenderer font() {
        if (instance == null) {
            instance = new FontRenderer();
        }
        return instance;
    }

    FontFace face(Weight weight) {
        return faces.computeIfAbsent(weight, key -> {
            final FontFace system = SystemFonts.open(family, key);
            return system != null ? system : new FreeTypeFace(library, key.filename);
        });
    }

    private static boolean validSize(float size) {
        return size > 0 && Float.isFinite(size);
    }

    private static boolean invisibleFormat(int codepoint) {
        return codepoint >= 0xAD && (Character.getType(codepoint) == Character.FORMAT
                || codepoint >= 0xFE00 && codepoint <= 0xFE0F
                || codepoint >= 0xE0100 && codepoint <= 0xE01EF);
    }

    private static boolean visible(FontFace.Metrics glyph, float x, float y, float size, Matrix3x2f pose,
                                   ScreenRectangle clip, float pixelX, float pixelY) {
        float width = glyph.width() * size;
        float height = glyph.height() * size;
        float centerX = x + glyph.left() * size + width * 0.5f;
        float centerY = y + glyph.top() * size + height * 0.5f;
        float clipX = pose.m00() * centerX + pose.m10() * centerY + pose.m20();
        float clipY = pose.m01() * centerX + pose.m11() * centerY + pose.m21();
        // Include the fractional raster placement and coverage padding at the viewport edge.
        float halfWidth = (Math.abs(pose.m00()) * width + Math.abs(pose.m10()) * height) * 0.5f + 2 / pixelX;
        float halfHeight = (Math.abs(pose.m01()) * width + Math.abs(pose.m11()) * height) * 0.5f + 2 / pixelY;
        return clipX + halfWidth > clip.left() && clipX - halfWidth < clip.right()
                && clipY + halfHeight > clip.top() && clipY - halfHeight < clip.bottom();
    }

    private static final class Bounds {
        private float left = Float.POSITIVE_INFINITY;
        private float top = Float.POSITIVE_INFINITY;
        private float right = Float.NEGATIVE_INFINITY;
        private float bottom = Float.NEGATIVE_INFINITY;

        void include(float left, float top, float right, float bottom) {
            this.left = Math.min(this.left, left);
            this.top = Math.min(this.top, top);
            this.right = Math.max(this.right, right);
            this.bottom = Math.max(this.bottom, bottom);
        }

        void includeTransformed(float left, float top, float width, float height, Matrix3x2f pose) {
            float centerX = left + width * 0.5f;
            float centerY = top + height * 0.5f;
            float x = pose.m00() * centerX + pose.m10() * centerY + pose.m20();
            float y = pose.m01() * centerX + pose.m11() * centerY + pose.m21();
            float halfWidth = (Math.abs(pose.m00()) * width + Math.abs(pose.m10()) * height) * 0.5f;
            float halfHeight = (Math.abs(pose.m01()) * width + Math.abs(pose.m11()) * height) * 0.5f;
            include(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
        }

        ScreenRectangle clip(ScreenRectangle clip) {
            int x0 = Math.max(Mth.floor(left), clip.left());
            int y0 = Math.max(Mth.floor(top), clip.top());
            int x1 = Math.min(Mth.ceil(right), clip.right());
            int y1 = Math.min(Mth.ceil(bottom), clip.bottom());
            return x1 > x0 && y1 > y0 ? new ScreenRectangle(x0, y0, x1 - x0, y1 - y0) : null;
        }
    }

    private static final class Batch {
        private final GlyphAtlas.Page page;
        private final List<GlyphRaster.Quad> quads = new ArrayList<>();
        private final Bounds bounds = new Bounds();

        private Batch(GlyphAtlas.Page page) {
            this.page = page;
        }

        private void add(GlyphRaster.Quad quad, Matrix3x2f pose) {
            quads.add(quad);
            bounds.includeTransformed(quad.x(), quad.y(), quad.width(), quad.height(), pose);
        }

        private void submit(GuiGraphicsExtractor graphics, Matrix3x2f pose, ScreenRectangle scissor, ScreenRectangle clip) {
            final ScreenRectangle visible = bounds.clip(clip);
            if (visible != null) {
                graphics.guiRenderState.addGuiElement(new GlyphRaster.Mesh(page.textureSetup(), pose, quads,
                        scissor, visible));
            }
        }
    }
}
