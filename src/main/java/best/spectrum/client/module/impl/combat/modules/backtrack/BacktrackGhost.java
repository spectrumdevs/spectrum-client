/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import best.spectrum.client.event.WorldRenderEvent;
import best.spectrum.client.util.render.Renderer3d;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartNames;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

final class BacktrackGhost {
    private static final double SNAP_DISTANCE_SQUARED = 8 * 8;
    private static final PlayerModel WIDE = createModel(false);
    private static final PlayerModel SLIM = createModel(true);

    private Vec3 older;
    private Vec3 previous;
    private Vec3 current;

    BacktrackGhost(Vec3 position) {
        older = previous = current = position;
    }

    private static PlayerModel createModel(boolean slim) {
        // Resource packs can replace every body cube with nested parts. Bake the untextured body independently.
        final PartDefinition root = PlayerModel.createMesh(CubeDeformation.NONE, slim).getRoot();
        root.retainExactParts(Set.of(PartNames.HEAD, PartNames.BODY, PartNames.LEFT_ARM, PartNames.RIGHT_ARM,
                PartNames.LEFT_LEG, PartNames.RIGHT_LEG));
        return new PlayerModel(root.bake(64, 64), slim);
    }

    static PlayerModel model(PlayerModelType type) {
        return type == PlayerModelType.SLIM ? SLIM : WIDE;
    }

    void update(Vec3 position) {
        older = previous;
        previous = current;
        current = position;
        if (previous.distanceToSqr(current) >= SNAP_DISTANCE_SQUARED) {
            older = previous = current;
        }
    }

    Vec3 position(float partialTick) {
        // A quadratic B-spline keeps velocity continuous across tick boundaries.
        final double t = Math.clamp(partialTick, 0D, 1D);
        final double from = 0.5 * (1 - t) * (1 - t);
        final double to = 0.5 * t * t;
        return older.scale(from).add(previous.scale(1 - from - to)).add(current.scale(to));
    }

    void render(WorldRenderEvent event, Player target, int fillColor, int outlineColor) {
        if (((fillColor | outlineColor) >>> 24) == 0) return;

        final Minecraft minecraft = Minecraft.getInstance();
        final LevelRenderState level = minecraft.gameRenderer.gameRenderState().levelRenderState;
        final AvatarRenderState avatar = targetPose(minecraft, level, target);
        if (avatar == null) return;

        final AvatarRenderer<?> renderer = minecraft.getEntityRenderDispatcher().getRenderer(avatar);
        final Vec3 origin = position(level.worldPartialTicks).add(renderer.getRenderOffset(avatar));
        final PlayerModel model = model(avatar.skin.model());
        model.setupAnim(avatar);

        final Renderer3d world = new Renderer3d(event);
        final Set<Edge> outline = new HashSet<>();
        model.root().visit(bodyPose(renderer, avatar), (pose, path, index, cube) -> {
            for (final ModelPart.Polygon face : cube.polygons) {
                final ModelPart.Vertex[] vertices = face.vertices();
                final Vec3 a = position(origin, pose, vertices[0]);
                final Vec3 normal = new Vec3(pose.transformNormal(face.normal(), new Vector3f()));
                if (normal.dot(event.cameraState().pos.subtract(a)) <= 0) continue;

                final Vec3 b = position(origin, pose, vertices[1]);
                final Vec3 c = position(origin, pose, vertices[2]);
                final Vec3 d = position(origin, pose, vertices[3]);
                if ((fillColor >>> 24) != 0) {
                    world.quad(a, b, c, d, fillColor, true);
                }
                if ((outlineColor >>> 24) != 0) {
                    addEdge(outline, a, b);
                    addEdge(outline, b, c);
                    addEdge(outline, c, d);
                    addEdge(outline, d, a);
                }
            }
        });
        for (final Edge edge : outline) {
            world.line(edge.from, edge.to, outlineColor, true);
        }
    }

    private static Vec3 position(Vec3 origin, PoseStack.Pose pose, ModelPart.Vertex vertex) {
        return origin.add(new Vec3(pose.pose().transformPosition(
                vertex.worldX(), vertex.worldY(), vertex.worldZ(), new Vector3f())));
    }

    private static void addEdge(Set<Edge> edges, Vec3 from, Vec3 to) {
        // Two visible faces traverse their shared edge in opposite directions.
        if (!edges.remove(new Edge(to, from))) {
            edges.add(new Edge(from, to));
        }
    }

    private static @Nullable AvatarRenderState targetPose(Minecraft minecraft, LevelRenderState level, Player target) {
        for (final EntityRenderState entity : level.entityRenderStates) {
            if (entity instanceof AvatarRenderState avatar && avatar.id == target.getId()) return avatar;
        }
        // The held position can be outside the camera while the latest one is visible.
        final EntityRenderState state = minecraft.getEntityRenderDispatcher().getRenderer(target)
                .createRenderState(target, level.worldPartialTicks);
        return state instanceof AvatarRenderState avatar ? avatar : null;
    }

    private static PoseStack bodyPose(AvatarRenderer<?> renderer, AvatarRenderState avatar) {
        final PoseStack pose = new PoseStack();
        if (avatar.hasPose(Pose.SLEEPING) && avatar.bedOrientation != null) {
            final float offset = 0.1F - avatar.eyeHeight;
            pose.translate(avatar.bedOrientation.getStepX() * offset, 0, avatar.bedOrientation.getStepZ() * offset);
        }

        // Match LivingEntityRenderer's transform order before visiting the untextured model.
        pose.scale(avatar.scale, avatar.scale, avatar.scale);
        renderer.setupRotations(avatar, pose, avatar.bodyRot, avatar.scale);
        pose.scale(-1, -1, 1);
        renderer.scale(avatar, pose);
        pose.translate(0F, -1.501F, 0F);
        return pose;
    }

    private record Edge(Vec3 from, Vec3 to) {
    }
}
