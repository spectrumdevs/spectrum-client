/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.hud;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import org.joml.Matrix3x2fStack;

import java.awt.Rectangle;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class HudWidget {
    private final String id;
    private final String name;
    private final float minWidth;
    private final float minHeight;
    private final Painter content;
    private final Placement home;
    private final Object horizontal = new Object();
    private final Object vertical = new Object();
    private final Object widthAnimation = new Object();
    private final Object heightAnimation = new Object();
    private final IntSetting scale = IntSetting.builder("scale")
            .description("Widget size relative to the HUD scale")
            .defaultValue(100).bounds(50, 200).step(1).unit("%").build();
    private final BooleanSetting backdrop = BooleanSetting.builder("backdrop")
            .description("Background behind the widget").build();
    private final List<Setting<?>> settings;
    private Placement placement;
    private boolean available = true;
    private float measuredWidth;
    private float measuredHeight;
    private float width;
    private float height;
    private float displayScale = 1;
    private float x;
    private float y;
    private float insetX;
    private float insetY;

    private HudWidget(Builder builder, Painter content) {
        id = builder.id;
        name = builder.name;
        minWidth = measuredWidth = width = builder.width;
        minHeight = measuredHeight = height = builder.height;
        home = placement = new Placement(builder.visible, builder.region, Flow.COLUMN, 0, 0);
        this.content = content;
        final Stream<Setting<?>> common = builder.backdrop ? Stream.of(scale, backdrop) : Stream.of(scale);
        settings = Stream.concat(common, content.settings().stream()).toList();
    }

    public static Builder builder(String id, String name) {
        return new Builder(id, name);
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public float x() {
        return x;
    }

    public float y() {
        return y;
    }

    public float width() {
        return width * displayScale;
    }

    float localWidth() {
        return width;
    }

    public float height() {
        return height * displayScale;
    }

    public Placement placement() {
        return placement;
    }

    public Painter content() {
        return content;
    }

    public boolean active() {
        return placement.visible() && available;
    }

    public boolean isCentered() {
        return content.screenCenter() != null;
    }

    public boolean tiled() {
        return active() && placement.region() != Region.FREE && !isCentered();
    }

    public void place(Placement placement) {
        this.placement = placement;
    }

    public List<Setting<?>> settings() {
        return settings;
    }

    float scaleFactor() {
        return scale.get() / 100f;
    }

    public Region defaultRegion() {
        return home.region();
    }

    public void reset() {
        placement = home;
        settings.forEach(Setting::reset);
    }

    public boolean contains(float px, float py) {
        return active() && px >= x && px < x + width() && py >= y && py < y + height();
    }

    void measure(boolean preview, boolean animate) {
        // A disabled external widget has returned to its mod. Never synthesize a sample for it.
        available = content.prepare(preview && placement.visible(), animate);
        if (!active()) return;
        final Size size = content.measure();
        measuredWidth = Math.max(minWidth, size.width());
        measuredHeight = Math.max(minHeight, size.height());
    }

    float targetWidth() {
        return measuredWidth * scaleFactor();
    }

    float targetHeight() {
        return measuredHeight * scaleFactor();
    }

    float insetX() {
        return insetX;
    }

    float insetY() {
        return insetY;
    }

    void target(float insetX, float insetY) {
        this.insetX = insetX;
        this.insetY = insetY;
    }

    @SuppressWarnings("try")
    void draw(GuiCanvas canvas, AnimationManager animations, float opacity, boolean dragging, Rectangle playerList) {
        final float reveal = animations.animate(this, active(), Motion.REVEAL);
        if (!available || reveal == 0 || dragging) {
            animations.remove(horizontal);
            animations.remove(vertical);
            animations.remove(widthAnimation);
            animations.remove(heightAnimation);
            animations.remove(scale);
            if (!available || reveal == 0) return;
        }
        // Animate toward the same measured bounds used to position neighbors this frame.
        width = animations.animate(widthAnimation, measuredWidth, Motion.REVEAL);
        height = animations.animate(heightAnimation, measuredHeight, Motion.REVEAL);
        displayScale = animations.animate(scale, scaleFactor(), Motion.REVEAL);
        final Region region = placement.region();
        final Center center = content.screenCenter();
        final float targetX = center != null ? canvas.width() / 2 - center.x() * scaleFactor()
                : region.right ? canvas.width() - insetX - targetWidth() : insetX;
        final float targetY = center != null ? canvas.height() / 2 - center.y() * scaleFactor()
                : region.bottom ? canvas.height() - insetY - targetHeight() : insetY;
        x = canvas.snap(animations.animate(horizontal, targetX, Motion.REVEAL));
        y = canvas.snap(animations.animate(vertical, targetY, Motion.REVEAL));

        // Check the animated slot in framebuffer pixels so touching edges stay visible at fractional HUD scales.
        if (playerList != null) {
            final float pixels = canvas.viewport().pixelScale();
            if (playerList.intersects(Math.round(x * pixels), Math.round(y * pixels),
                    width() * pixels, height() * pixels)) return;
        }

        canvas.opacity(opacity * reveal);
        final Matrix3x2fStack pose = canvas.graphics().pose();
        pose.pushMatrix().translate(x, y).scale(displayScale);
        try {
            if (backdrop.get()) {
                canvas.rect(0, 0, width, height, 0xc70a1e36);
            }
            if (reveal * opacity < 1 || width != measuredWidth || height != measuredHeight) {
                // Keep incoming and departing rows inside the moving edge. The player portrait needs a clip to fade.
                try (GuiCanvas.Clip ignored = canvas.clip(0, 0, width, height * reveal * opacity)) {
                    content.draw(canvas, 0, 0, measuredWidth, measuredHeight);
                }
            } else {
                content.draw(canvas, 0, 0, measuredWidth, measuredHeight);
            }
        } finally {
            pose.popMatrix();
        }
    }

    public record Size(float width, float height) {
        private static final Size EMPTY = new Size(0, 0);
    }

    public record Center(float x, float y) {
    }

    @FunctionalInterface
    public interface Painter {
        void draw(GuiCanvas canvas, float x, float y, float width, float height);

        default void beginFrame() {
        }

        /** Returns whether the widget has content for this pass, independent of its saved toggle. */
        default boolean prepare(boolean preview, boolean animate) {
            return true;
        }

        /** Local point temporarily pinned to the screen center, independent of the saved placement. */
        default Center screenCenter() {
            return null;
        }

        default List<Setting<?>> settings() {
            return List.of();
        }

        default Size measure() {
            return Size.EMPTY;
        }
    }

    public static final class Builder {
        private final String id;
        private final String name;
        private Region region = Region.TOP_LEFT;
        private boolean visible = true;
        private boolean backdrop = true;
        private float width;
        private float height;

        private Builder(String id, String name) {
            this.id = id;
            this.name = name;
        }

        public Builder at(Region region) {
            this.region = region;
            return this;
        }

        public Builder disabledByDefault() {
            visible = false;
            return this;
        }

        public Builder withoutBackdrop() {
            backdrop = false;
            return this;
        }

        public Builder size(float width, float height) {
            this.width = width;
            this.height = height;
            return this;
        }

        public HudWidget draw(Painter painter) {
            return new HudWidget(this, painter);
        }

        public HudWidget text(String label, Supplier<String> value) {
            return draw(new Text(label, value));
        }
    }

    private static final class Text implements Painter {
        private final String label;
        private final Supplier<String> value;
        private String text;
        private int fontRevision;
        private float valueWidth;
        private Size size;

        private Text(String label, Supplier<String> value) {
            this.label = label + " ";
            this.value = value;
        }

        @Override
        public Size measure() {
            final String next = value.get();
            if (!next.equals(text) || fontRevision != FontRenderer.revision()) {
                fontRevision = FontRenderer.revision();
                text = next;
                valueWidth = FontRenderer.width(text, HudText.SIZE, HudText.WEIGHT);
                size = new Size(FontRenderer.width(label, HudText.SIZE, HudText.WEIGHT) + valueWidth, HudText.height());
            }
            return size;
        }

        @Override
        public void draw(GuiCanvas canvas, float x, float y, float width, float height) {
            final float baseline = y + FontRenderer.baseline(HudText.SIZE, HudText.WEIGHT, height);
            canvas.text(label, x, baseline, HudText.SIZE, HudText.WEIGHT, HudText.LABEL);
            canvas.text(text, x + width - valueWidth, baseline, HudText.SIZE, HudText.WEIGHT, 0xfff9fcff);
        }
    }
}
