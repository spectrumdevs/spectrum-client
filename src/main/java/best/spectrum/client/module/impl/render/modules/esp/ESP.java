/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules.esp;

import best.spectrum.client.event.InGameOverlayRenderEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldRenderEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.util.color.Rgba;
import best.spectrum.client.util.render.BoxProjection;
import best.spectrum.client.util.render.Renderer3d;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

import java.util.Collections;
import java.util.Set;
import java.util.function.BiConsumer;

public final class ESP extends Module {
    private enum Mode {
        TWO_D, BOX, GLOW;

        @Override
        public String toString() {
            return this == TWO_D ? "2D" : name();
        }
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Highlight style").defaultValue(Mode.TWO_D).build();
    private final RegistryMultiSelectSetting<EntityType<?>> entities =
            RegistryMultiSelectSetting.builder("entities", BuiltInRegistries.ENTITY_TYPE)
                    .description("Entity types to highlight")
                    .defaultValue(Set.of(EntityTypes.PLAYER, EntityTypes.ITEM)).build();
    private final ColorSetting color = ColorSetting.builder("color")
            .description("Highlight color").defaultValue(Rgba.fromArgb(0xff54eaff)).build();

    public ESP() {
        super("ESP", "Highlight selected entities through blocks");
        addSettings(mode, entities, color);
    }

    private boolean matches(Entity entity) {
        return entities.get().contains(entity.getType()) && entity != Minecraft.getInstance().player
                && entity.isAlive() && !entity.isRemoved();
    }

    public int glowColor(Entity entity) {
        if (mode.get() != Mode.GLOW || color.get().alpha() == 0 || !matches(entity)
                || GlowMask.TYPES.contains(entity.getType())) return EntityRenderState.NO_OUTLINE;
        return color.get().argb();
    }

    @Subscribe
    private void onOverlayRender(InGameOverlayRenderEvent event) {
        if (event.layer() != InGameOverlayRenderEvent.Layer.BEHIND_SCREEN || mode.get() != Mode.TWO_D) return;
        final Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        if (!camera.isInitialized()) return;

        final GuiGraphicsExtractor graphics = event.graphics();
        final Matrix4f projection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        final int argb = color.get().argb();
        forEachBox(camera.getCullFrustum(), (entity, box) -> {
            final ScreenRectangle bounds = BoxProjection.project(box, projection, camera.position(),
                    graphics.guiWidth(), graphics.guiHeight());
            if (bounds == null) return;
            graphics.outline(bounds.left(), bounds.top(), bounds.width(), bounds.height(), argb);
        });
    }

    @Subscribe
    private void onWorldRender(WorldRenderEvent event) {
        final int argb = color.get().argb();
        if (mode.get() == Mode.BOX) {
            final Renderer3d renderer = new Renderer3d(event);
            forEachBox(event.cameraState().cullFrustum, (entity, box) -> renderer.wireCuboid(box, argb, true));
        } else if (mode.get() == Mode.GLOW && !Collections.disjoint(entities.get(), GlowMask.TYPES)) {
            forEachBox(event.cameraState().cullFrustum, (entity, box) -> GlowMask.submit(event, entity, box, argb));
        }
    }

    private void forEachBox(Frustum frustum, BiConsumer<Entity, AABB> draw) {
        final Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || entities.get().isEmpty() || color.get().alpha() == 0) return;

        for (final Entity entity : client.level.entitiesForRendering()) {
            if (!matches(entity)) continue;
            if (mode.get() == Mode.GLOW && !GlowMask.TYPES.contains(entity.getType())) continue;
            final boolean frozen = client.level.tickRateManager().isEntityFrozen(entity);
            final float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(!frozen);
            final AABB box = bounds(entity, partialTick);
            if (frustum.isVisible(box)) {
                draw.accept(entity, box);
            }
        }
    }

    private static AABB bounds(Entity entity, float partialTick) {
        final AABB box = entity.getInterpolatedBoundingBox(partialTick);
        if (entity instanceof ItemEntity item) {
            // Dropped items bob above their small ground-level hitbox.
            final float bob = 0.1F * Mth.sin((item.tickCount + partialTick) / 10 + item.bobOffs) + 0.1F;
            return AABB.ofSize(box.getBottomCenter().add(0, 0.3125 + bob, 0), 0.5, 0.5, 0.5);
        }
        if (box.getXsize() == 0 || box.getYsize() == 0 || box.getZsize() == 0) return box.inflate(0.125);
        if (entity instanceof LivingEntity living) {
            // Leave room for heads and arms outside the collision box.
            final float scale = living.getScale();
            return box.inflate(0.075 * scale, 0, 0.075 * scale).expandTowards(0, 0.125 * scale, 0);
        }
        return box;
    }
}
