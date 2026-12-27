/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.FloatSetting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.world.InteractionHand;

public final class ViewModel extends Module {
    private final FloatSetting positionX = FloatSetting.builder("x")
            .displayName("Offset X")
            .description("Horizontal item offset")
            .bounds(-3F, 3F)
            .precision(2)
            .build();
    private final FloatSetting positionY = FloatSetting.builder("y")
            .displayName("Offset Y")
            .description("Vertical item offset")
            .bounds(-3F, 3F)
            .precision(2)
            .build();
    private final FloatSetting positionZ = FloatSetting.builder("z")
            .displayName("Offset Z")
            .description("Item depth offset")
            .bounds(-3F, 3F)
            .precision(2)
            .build();
    private final FloatSetting scaleX = FloatSetting.builder("scale-x")
            .description("Item width multiplier")
            .defaultValue(1F)
            .bounds(0.1F, 2F)
            .precision(2)
            .build();
    private final FloatSetting scaleY = FloatSetting.builder("scale-y")
            .description("Item height multiplier")
            .defaultValue(1F)
            .bounds(0.1F, 2F)
            .precision(2)
            .build();
    private final FloatSetting scaleZ = FloatSetting.builder("scale-z")
            .description("Item depth multiplier")
            .defaultValue(1F)
            .bounds(0.1F, 2F)
            .precision(2)
            .build();
    private final FloatSetting rotateX = FloatSetting.builder("rotate-x")
            .description("Rotation around the X axis in degrees")
            .bounds(-180F, 180F)
            .unit("°")
            .build();
    private final FloatSetting rotateY = FloatSetting.builder("rotate-y")
            .description("Rotation around the Y axis in degrees")
            .bounds(-180F, 180F)
            .unit("°")
            .build();
    private final FloatSetting rotateZ = FloatSetting.builder("rotate-z")
            .description("Rotation around the Z axis in degrees")
            .bounds(-180F, 180F)
            .unit("°")
            .build();

    public ViewModel() {
        super("ViewModel", "Customize how held items appear in first person");
        addSettings(positionX, positionY, positionZ, scaleX, scaleY, scaleZ, rotateX, rotateY, rotateZ);
    }

    public static void applyActive(PoseStack pose, InteractionHand hand) {
        ModuleManager.getInstance().active(ViewModel.class).ifPresent(module -> module.apply(pose, hand));
    }

    private void apply(PoseStack pose, InteractionHand hand) {
        final float mirror = hand == InteractionHand.MAIN_HAND ? 1F : -1F;
        pose.scale(scaleX.get(), scaleY.get(), scaleZ.get());
        pose.rotateDegrees(Axis.XP, rotateX.get());
        pose.translate(positionX.get() * mirror, positionY.get(), positionZ.get());
        pose.rotateDegrees(Axis.YP, rotateY.get() * mirror);
        pose.rotateDegrees(Axis.ZP, rotateZ.get() * mirror);
    }
}
