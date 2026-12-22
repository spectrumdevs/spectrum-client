/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules;

import best.spectrum.client.event.LocalPlayerPoseEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

public final class Rotations extends Module {
    private enum Mode {
        SMOOTH, SERVER
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .defaultValue(Mode.SMOOTH)
            .description("Interpolate turns or display the latest direction sent to the server")
            .build();
    private final IntSetting smoothness = IntSetting.builder("smoothness")
            .defaultValue(100).bounds(5, 200).step(1).unit("ms")
            .visibleWhen(() -> mode.get() == Mode.SMOOTH)
            .description("Time to complete a turn")
            .build();

    private final Interpolation interpolation = new Interpolation();

    public Rotations() {
        super("Rotations", "Show silent rotations on your third-person player model");
        addSettings(mode, smoothness);
    }

    @Override
    protected void onDisable() {
        interpolation.reset();
    }

    @Subscribe
    private void onLocalPlayerPose(LocalPlayerPoseEvent event) {
        final RotationManager rotations = RotationManager.getInstance();
        final int duration = mode.get() == Mode.SMOOTH ? smoothness.get() : 0;
        interpolation.apply(event.state(), rotations.silentRotation(), rotations.silentChangedNanos(),
                System.nanoTime(), duration, rotations.generation());
    }

    static final class Interpolation {
        private record Pose(float bodyYaw, float headOffset, float pitch) {
        }

        private @Nullable Pose from;
        private @Nullable Pose target;
        private float destinationYaw;
        private long startedAt;
        private long generation;

        void reset() {
            from = null;
            target = null;
        }

        void apply(AvatarRenderState state, @Nullable Rotation silent, long changedAt, long now,
                   int durationMs, long generation) {
            if (this.generation != generation) {
                reset();
                this.generation = generation;
            }
            if (silent == null && target == null && from == null) return;

            // A null target follows vanilla's live strafe and camera pose throughout the return.
            final Pose vanilla = new Pose(state.bodyRot, state.yRot, state.xRot);
            final Pose next = silent == null ? null : new Pose(silent.yaw(), 0F, silent.pitch());
            if (!Objects.equals(target, next)) {
                from = at(target == null ? vanilla : target, changedAt, durationMs);
                target = next;
                destinationYaw = from.bodyYaw();
                startedAt = changedAt;
            }

            final Pose destination = target == null ? vanilla : target;
            final Pose pose = at(destination, now, durationMs);
            if (pose == destination) {
                from = null;
            }
            if (pose == vanilla) return;

            state.bodyRot = pose.bodyYaw();
            state.yRot = pose.headOffset();
            state.xRot = pose.pitch();
        }

        private Pose at(Pose destination, long now, int durationMs) {
            if (from == null || durationMs == 0) return destination;
            final float progress = (now - startedAt) / (durationMs * 1_000_000F);
            if (progress >= 1F) return destination;
            if (progress <= 0F) return from;

            // Keep the return continuous if the moving camera crosses the opposite yaw.
            destinationYaw += Mth.wrapDegrees(destination.bodyYaw() - destinationYaw);
            final float eased = progress * (2F - progress);
            return new Pose(Mth.lerp(eased, from.bodyYaw(), destinationYaw),
                    Mth.lerp(eased, from.headOffset(), destination.headOffset()),
                    Mth.lerp(eased, from.pitch(), destination.pitch()));
        }
    }
}
