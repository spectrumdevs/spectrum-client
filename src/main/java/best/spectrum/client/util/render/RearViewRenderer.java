/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

public final class RearViewRenderer implements AutoCloseable {
    public static final RearViewRenderer INSTANCE = new RearViewRenderer();

    private final LevelRenderState state = new LevelRenderState();
    private final ObjectArrayList<RenderSection> sections = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> nearby = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> updates = new ObjectArrayList<>();
    private final RearCamera camera = new RearCamera();
    private TextureTarget target;
    private TextureSetup texture;
    private ProjectionMatrixBuffer projection;
    private GlobalSettingsUniform globals;
    private int width;
    private int height;
    private boolean lockPitch;
    private boolean ready;
    private boolean rendering;

    private RearViewRenderer() {
    }

    public void beginFrame() {
        if (width == 0) {
            close();
        }
        width = 0;
        if (!ready) return;
        ready = false;
        state.reset();
        sections.clear();
        nearby.clear();
        updates.clear();
        camera.reset();
    }

    public void request(float width, float height, boolean lockPitch) {
        this.width = Math.max(1, Math.round(width));
        this.height = Math.max(1, Math.round(height));
        this.lockPitch = lockPitch;
    }

    public void prepare(Minecraft client, Camera main, DeltaTracker delta) {
        if (width == 0 || !main.isInitialized() || main.entity() == null || main.isPanoramicMode()) return;
        final CameraRenderState rear = state.cameraRenderState;
        main.extractRenderState(rear, delta);
        final GameRenderState game = client.gameRenderer.gameRenderState();
        camera.align(main, rear, (float) width / height, game.optionsRenderState.fov, lockPitch);
        rear.fogType = main.getFogType();
        rear.fogData = game.levelRenderState.cameraRenderState.fogData;

        if (target == null) {
            target = new TextureTarget("RearView", width, height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
            projection = new ProjectionMatrixBuffer("RearView");
            globals = new GlobalSettingsUniform();
        } else if (target.width != width || target.height != height) {
            target.resize(width, height);
            texture = null;
        }
        if (texture == null) {
            texture = TextureSetup.singleTexture(target.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        }
        ready = true;
    }

    public boolean isReady() {
        return ready;
    }

    public void collectSections(LevelRenderer renderer) {
        renderer.sectionOcclusionGraph().addSectionsInFrustum(state.cameraRenderState.cullFrustum, sections, nearby);
    }

    public Camera camera() {
        return camera;
    }

    public LevelRenderState state() {
        return state;
    }

    public ObjectArrayList<RenderSection> sections() {
        return sections;
    }

    public ObjectArrayList<RenderSection> updates(ObjectArrayList<RenderSection> front) {
        // Vanilla clears each section's dirty flag as it visits it, including sections seen by both cameras.
        updates.addAll(front);
        updates.addAll(sections);
        return updates;
    }

    public boolean isRendering() {
        return rendering;
    }

    public TextureTarget target() {
        return target;
    }

    public TextureSetup texture() {
        return ready ? texture : null;
    }

    public void render(LevelRenderer renderer, GameRenderState game, GraphicsResourceAllocator allocator,
                       GpuBufferSlice fog) {
        if (!ready) return;

        final LevelRenderState level = game.levelRenderState;
        final CameraRenderState front = level.cameraRenderState;
        final boolean resetSky = level.shouldResetSkyRenderer;
        final boolean resetSampler = level.shouldResetChunkLayerSampler;
        final OptionsRenderState options = game.optionsRenderState;
        final GpuBuffer previousGlobals = RenderSystem.getGlobalSettingsUniform();
        final GpuBufferSlice previousProjection = RenderSystem.getProjectionMatrixBuffer();
        final ProjectionType previousType = RenderSystem.getProjectionType();
        rendering = true;
        try {
            level.cameraRenderState = state.cameraRenderState;
            // The main pass has already applied resource changes for this frame.
            level.shouldResetSkyRenderer = false;
            level.shouldResetChunkLayerSampler = false;
            globals.update(width, height, options.glintStrength, level.gameTime, level.worldPartialTicks,
                    options.menuBackgroundBlurriness, state.cameraRenderState.pos,
                    options.textureFiltering == TextureFilteringMethod.RGSS);
            RenderSystem.setProjectionMatrix(projection.getBuffer(state.cameraRenderState.projectionMatrix),
                    ProjectionType.PERSPECTIVE);
            renderer.render(allocator, false, state.cameraRenderState, fog, false);
        } finally {
            rendering = false;
            level.cameraRenderState = front;
            level.shouldResetSkyRenderer = resetSky;
            level.shouldResetChunkLayerSampler = resetSampler;
            RenderSystem.setProjectionMatrix(previousProjection, previousType);
            RenderSystem.setGlobalSettingsUniform(previousGlobals);
        }
    }

    @Override
    public void close() {
        if (target == null) return;
        target.destroyBuffers();
        target = null;
        texture = null;
        projection.close();
        globals.close();
    }

    private static final class RearCamera extends Camera {
        void align(Camera main, CameraRenderState rear, float aspect, int baseFov, boolean lockPitch) {
            final Entity entity = main.entity();
            final float partial = rear.cameraEntityPartialTicks;
            setEntity(entity);
            setPosition(main.isDetached() ? entity.getEyePosition(partial) : main.position());
            setRotation(entity.getViewYRot(partial) + 180, lockPitch ? 0 : -entity.getViewXRot(partial));
            rear.pos = position();
            rear.blockPos = blockPosition();
            rear.isFirstPerson = true;
            rear.yRot = yRot();
            rear.xRot = xRot();
            rear.orientation.set(rotation());
            getViewRotationMatrix(rear.viewRotationMatrix);
            rear.projectionMatrix.m00(rear.projectionMatrix.m11() / aspect);

            // The occlusion graph backs up until an entire 8-block cube fits, even when zoomed in.
            final float fov = (float) Math.toRadians(Math.max(main.getFov(), baseFov));
            final Matrix4f culling = new Matrix4f().perspective(fov, Math.max(.5f, aspect),
                    PROJECTION_Z_NEAR, rear.depthFar);
            rear.cullFrustum = new Frustum(rear.viewRotationMatrix, culling);
            rear.cullFrustum.prepare(rear.pos.x, rear.pos.y, rear.pos.z);
        }
    }
}
