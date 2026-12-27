/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules.esp;

import best.spectrum.client.event.WorldRenderEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

// These renderers submit no model to Minecraft's entity outline pass.
final class GlowMask {
    static final Set<EntityType<?>> TYPES = Set.of(
            EntityTypes.AREA_EFFECT_CLOUD, EntityTypes.EXPERIENCE_ORB, EntityTypes.FISHING_BOBBER,
            EntityTypes.INTERACTION, EntityTypes.LIGHTNING_BOLT, EntityTypes.MARKER,
            EntityTypes.PAINTING, EntityTypes.TEXT_DISPLAY);
    private static final Identifier ORB = Identifier.withDefaultNamespace("textures/entity/experience/experience_orb.png");
    private static final Identifier BOBBER = Identifier.withDefaultNamespace("textures/entity/fishing/fishing_hook.png");
    private static final ModelPart.Cube UNIT_CUBE = CubeListBuilder.create().addBox(0, 0, 0, 16, 16, 16)
            .getCubes().getFirst().bake(64, 32);

    private GlowMask() {
    }

    static void submit(WorldRenderEvent event, Entity entity, AABB box, int argb) {
        final Vec3 camera = event.cameraState().pos;
        final PoseStack pose = new PoseStack();
        if (entity instanceof ExperienceOrb orb) {
            final int icon = orb.getIcon();
            pose.translate(box.getBottomCenter().subtract(camera).add(0, 0.1, 0));
            pose.rotate(event.cameraState().orientation);
            pose.scale(0.3F, 0.3F, 0.3F);
            pose.translate(0, 0.25, 0);
            sprite(event, pose, ORB, icon % 4 * 0.25F, icon / 4 * 0.25F, 0.25F, argb);
        } else if (entity.getType() == EntityTypes.FISHING_BOBBER) {
            pose.translate(box.getBottomCenter().subtract(camera));
            pose.rotate(event.cameraState().orientation);
            pose.scale(0.5F, 0.5F, 0.5F);
            sprite(event, pose, BOBBER, 0, 0, 1, argb);
        } else {
            pose.translate(box.minX - camera.x, box.minY - camera.y, box.minZ - camera.z);
            pose.scale((float) box.getXsize(), (float) box.getYsize(), (float) box.getZsize());
            // Only the texture's alpha is sampled, so use a fully opaque mask for bounds.
            event.collector().submitCustomGeometry(pose, RenderTypes.outline(MissingTextureAtlasSprite.getLocation()),
                    (transform, vertices) -> UNIT_CUBE.compile(transform, vertices, 0, 0, argb));
        }
    }

    private static void sprite(WorldRenderEvent event, PoseStack pose, Identifier texture,
                               float u, float v, float size, int argb) {
        event.collector().submitCustomGeometry(pose, RenderTypes.outline(texture), (transform, vertices) -> {
            vertices.addVertex(transform, -0.5F, -0.5F, 0).setColor(argb).setUv(u, v + size);
            vertices.addVertex(transform, 0.5F, -0.5F, 0).setColor(argb).setUv(u + size, v + size);
            vertices.addVertex(transform, 0.5F, 0.5F, 0).setColor(argb).setUv(u + size, v);
            vertices.addVertex(transform, -0.5F, 0.5F, 0).setColor(argb).setUv(u, v);
        });
    }
}
