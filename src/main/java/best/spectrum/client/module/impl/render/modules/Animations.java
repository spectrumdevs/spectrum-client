/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules;

import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.LocalPlayerPoseEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.combat.modules.aura.Aura;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumSetting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

public final class Animations extends Module {
    private enum Mode {
        V1_7, PUSHDOWN, ASTOLFO, REMIX, SIGMA, EXHIBITION, MOON, AVATAR, JIGSAW, SPIN, DORTWARE;

        @Override
        public String toString() {
            return this == V1_7 ? "1.7" : name();
        }
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .defaultValue(Mode.V1_7)
            .description("Sword blocking and block-hit animation")
            .build();
    private final BooleanSetting auraOnly = BooleanSetting.builder("aura-only")
            .description("Only change sword animations while Aura has a target")
            .build();

    public Animations() {
        super("Animations", "Customize sword blocking and block-hit animations");
        addSettings(mode, auraOnly);
    }

    private static @Nullable Animations active() {
        return ModuleManager.getInstance().active(Animations.class).filter(Animations::applies).orElse(null);
    }

    private boolean applies() {
        return !auraOnly.get() || Aura.isTargeting() || Aura.isFakeBlocking();
    }

    public static @Nullable Animations blocking(AvatarRenderState avatar, InteractionHand hand, ItemStack stack) {
        if (!stack.is(ItemTags.SWORDS)) return null;
        final Animations animations = active();
        if (animations == null) return null;
        if (avatar.isUsingItem) {
            return hand == avatar.useItemHand && stack.getUseAnimation() == ItemUseAnimation.BLOCK ? animations : null;
        }
        return hand == InteractionHand.MAIN_HAND && shouldPoseAsBlocking(avatar) ? animations : null;
    }

    private static boolean shouldPoseAsBlocking(AvatarRenderState avatar) {
        if (!avatar.getMainHandItemStack().is(ItemTags.SWORDS)) return false;
        final Minecraft minecraft = Minecraft.getInstance();
        final boolean manual = minecraft.gui.screen() == null && minecraft.options.keyUse.isDown();
        return manual || Aura.isFakeBlocking();
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onLocalPlayerPose(LocalPlayerPoseEvent event) {
        final AvatarRenderState avatar = event.state();
        if (avatar.isUsingItem || !shouldPoseAsBlocking(avatar) || !applies()) return;
        if (avatar.mainArm == HumanoidArm.RIGHT) {
            avatar.rightArmPose = HumanoidModel.ArmPose.BLOCK;
        } else {
            avatar.leftArmPose = HumanoidModel.ArmPose.BLOCK;
        }
    }

    public static void applyIdleTilt(PoseStack pose, HumanoidArm arm, ItemStack stack) {
        if (!stack.is(ItemTags.SWORDS)) return;
        final Animations animations = active();
        if (animations != null && animations.mode.get() == Mode.V1_7) {
            tilt(pose, arm == HumanoidArm.RIGHT ? 1F : -1F);
        }
    }

    private static void tilt(PoseStack pose, float side) {
        final float scale = 0.7585F / 0.86F;
        pose.scale(scale, scale, scale);
        pose.translate(-0.084F * side, 0.059F, 0.08F);
        pose.rotateDegrees(Axis.YP, 5F * side);
    }

    public void applyBlock(PoseStack pose, HumanoidArm arm, float attack) {
        final Mode preset = mode.get();
        final float side = arm == HumanoidArm.RIGHT ? 1F : -1F;
        final float swing = Math.clamp(attack, 0F, 1F);
        final float sine = (float) Math.sin(Math.sqrt(swing) * Math.PI);
        final float quadratic = (float) Math.sin(swing * swing * Math.PI);
        // Modern attacks reset equip progress. Applying that drop here hides the sword during rapid hits.
        if (preset == Mode.V1_7) {
            pose.translate(0.56F * side, -0.52F, -0.72F);
            swing(pose, side, sine, quadratic, 80F);
            pose.rotateDegrees(Axis.YP, -45F * side);
            // Minecraft's sword block transform, applied after the attack swing.
            pose.translate(-0.14142136F * side, 0.08F, 0.14142136F);
            pose.rotateDegrees(Axis.XP, -102.25F);
            pose.rotateDegrees(Axis.YP, 13.365F * side);
            pose.rotateDegrees(Axis.ZP, 78.05F * side);
            tilt(pose, side);
            return;
        }

        positionSword(pose, preset, side, sine, quadratic);
        animateSwing(pose, preset, side, swing, sine);

        pose.translate(-0.5F * side, 0.2F, 0F);
        pose.rotateDegrees(Axis.YP, 30F * side);
        pose.rotateDegrees(Axis.XP, -80F);
        pose.rotateDegrees(Axis.YP, 60F * side);
        if (preset == Mode.REMIX) {
            final float remix = (float) Math.sin(Math.sqrt(swing) * 3.83F);
            pose.translate(-0.5F * side, 0.2F, 0.2F);
            rotate(pose, -43F * remix * side, 58F * side, 23F, 45F);
        }

        // Compensate for modern item models already applying the first-person scale and yaw.
        pose.scale(2.5F, 2.5F, 2.5F);
        pose.rotateDegrees(Axis.YP, -45F * side);
    }

    private static void positionSword(PoseStack pose, Mode preset, float side, float sine, float quadratic) {
        if (preset == Mode.SPIN) {
            final long millis = System.nanoTime() / 1_000_000L;
            pose.rotateDegrees(Axis.ZP, -Math.floorMod(millis, 850L) * (360F / 850F) * side);
        }
        if (preset == Mode.EXHIBITION) {
            pose.translate(0F, -0.1F, 0F);
        }
        pose.translate(0.56F * side, preset == Mode.JIGSAW ? -0.42F : -0.52F, -0.72F);
        switch (preset) {
            case REMIX -> swing(pose, side, (float) Math.sin(Math.sqrt(0.83F) * Math.PI),
                    (float) Math.sin(0.83F * 0.83F * Math.PI), 80F);
            case AVATAR -> swing(pose, side, sine, quadratic, 40F);
            case JIGSAW -> {
                pose.translate(0.1F * sine * side, -0.15F * quadratic, -0.22F * sine);
                pose.rotateDegrees(Axis.YP, 25F * quadratic * side);
                pose.rotateDegrees(Axis.ZP, -20F * sine * side);
                pose.rotateDegrees(Axis.XP, -80F * sine);
            }
            default -> pose.rotateDegrees(Axis.YP, 45F * side);
        }
        if (preset != Mode.JIGSAW) {
            pose.scale(0.4F, 0.4F, 0.4F);
        }
    }

    private static void animateSwing(PoseStack pose, Mode preset, float side, float swing, float sine) {
        switch (preset) {
            case PUSHDOWN -> {
                rotate(pose, -20F * sine * side, sine * 0.5F * side, 1F, 4F);
                rotate(pose, -30F * sine * side, side, sine / 3F, 0F);
            }
            case ASTOLFO, MOON -> {
                final boolean moon = preset == Mode.MOON;
                pose.translate(-0.08F * side, 0.12F, 0F);
                rotate(pose, (moon ? -32.5F : -29F) * sine * side, sine * 0.5F * side, 1F, moon ? 4F : 0.5F);
                rotate(pose, (moon ? -60F : -43F) * sine * side, side, sine / 3F, 0F);
            }
            case SIGMA -> {
                rotate(pose, -27.5F * sine * side, -8F * side, 0F, 9F);
                rotate(pose, -45F * sine * side, side, sine * 0.5F, 0F);
                pose.translate(-0.1F * side, 0.3F, 0.1F);
            }
            case EXHIBITION -> {
                pose.translate(0.1F * side, 0.4F, -0.1F);
                rotate(pose, -30F * sine * side, sine * 0.5F * side, 0F, 9F);
                rotate(pose, -50F * sine * side, 0.8F * side, sine * 0.5F, 0F);
            }
            case DORTWARE -> {
                rotate(pose, -10F * sine * side, 0F, 15F * side, 200F);
                rotate(pose, -10F * sine * side, 300F * side, sine * 0.5F, 1F);
                pose.translate(1.3F * side, 0.1F, -0.3F);
                final float alternate = (float) Math.sin(Math.sqrt(swing) * Math.PI - 3);
                rotate(pose, 13F * alternate * side, -10F * side, -1.4F, -10F);
            }
        }
    }

    private static void swing(PoseStack pose, float side, float sine, float quadratic, float degrees) {
        pose.rotateDegrees(Axis.YP, (45F - 20F * quadratic) * side);
        pose.rotateDegrees(Axis.ZP, -20F * sine * side);
        pose.rotateDegrees(Axis.XP, -degrees * sine);
    }

    private static void rotate(PoseStack pose, float degrees, float x, float y, float z) {
        pose.rotate(new Quaternionf().rotationAxis((float) Math.toRadians(degrees), x, y, z));
    }
}
