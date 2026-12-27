/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.render;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import org.joml.Matrix3x2fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

public final class PlayerRenderer {
    private static final float MAX_YAW = 60;
    private static final Quaternionfc PORTRAIT_ROTATION = new Quaternionf().rotationZ((float) Math.PI);

    private EntityModelSet previewModels;
    private GameProfile previewProfile;
    private PlayerSkinWidget preview;

    public void draw(GuiGraphicsExtractor graphics, float left, float top, float right, float bottom) {
        // The entity and skin extractors expect coordinates after the GUI pose's scale and translation.
        final Matrix3x2fc pose = graphics.pose();
        final int x0 = Math.round(pose.m00() * left + pose.m20());
        final int y0 = Math.round(pose.m11() * top + pose.m21());
        final int x1 = Math.round(pose.m00() * right + pose.m20());
        final int y1 = Math.round(pose.m11() * bottom + pose.m21());
        final int width = x1 - x0;
        final int height = y1 - y0;
        if (width <= 0 || height <= 0) return;

        final Minecraft minecraft = Minecraft.getInstance();
        final LocalPlayer player = minecraft.player;
        if (player == null) {
            drawPreview(minecraft, graphics, x0, y0, width, height);
            return;
        }

        final float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        final EntityRenderState state = minecraft.getEntityRenderDispatcher().getRenderer(player)
                .createRenderState(player, partialTick);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.nameTag = null;
        state.scoreText = null;
        float tilt = 0;
        if (state instanceof LivingEntityRenderState living) {
            living.boundingBoxWidth /= living.scale;
            living.boundingBoxHeight /= living.scale;
            living.eyeHeight /= living.scale;
            living.scale = 1;

            // Head yaw is relative to the body, so split the capped turn between them.
            final float look = Mth.wrapDegrees(player.getViewYRot(partialTick) - living.bodyRot);
            final float yaw = Math.clamp(look, -MAX_YAW, MAX_YAW);
            final float bodyYaw = yaw * 2 / 3;
            living.bodyRot = 180 + bodyYaw;
            living.yRot = yaw - bodyYaw;

            // Swimming and gliding already tilt the entire model in the vanilla renderer.
            if (living.hasPose(Pose.STANDING) || living.hasPose(Pose.CROUCHING)) {
                tilt = -living.xRot * .2f * Mth.DEG_TO_RAD;
                living.xRot *= .5f;
            }
            if (living instanceof AvatarRenderState avatar) {
                avatar.shouldApplyFlyingYRot = false;
            }
        }

        final float scale = Math.min(width * 0.72f, height * 0.45f);
        final Vector3f center = new Vector3f(0, state.boundingBoxHeight / 2 + 0.0625f, 0);
        final Quaternionf camera = new Quaternionf().rotationX(tilt);
        final Quaternionf rotation = PORTRAIT_ROTATION.mul(camera, new Quaternionf());
        graphics.entity(state, scale, center, rotation, camera, x0, y0, x1, y1);
    }

    private void drawPreview(Minecraft minecraft, GuiGraphicsExtractor graphics, int left, int top,
                             int width, int height) {
        final EntityModelSet models = minecraft.getEntityModels();
        if (models == EntityModelSet.EMPTY) return;

        final PlayerSkinWidget widget = preview(minecraft, models, minecraft.getGameProfile());
        final int fittedHeight = Math.min(height, Math.round(width * 1.6f));
        widget.setRectangle(width, fittedHeight, left, top + (height - fittedHeight) / 2);
        widget.extractRenderState(graphics);
    }

    PlayerSkinWidget preview(Minecraft minecraft, EntityModelSet models, GameProfile profile) {
        if (previewModels != models || !profile.equals(previewProfile)) {
            preview = new PlayerSkinWidget(0, 0, models, minecraft.getSkinManager().createLookup(profile, true));
            previewModels = models;
            previewProfile = profile;
        }
        return preview;
    }
}
