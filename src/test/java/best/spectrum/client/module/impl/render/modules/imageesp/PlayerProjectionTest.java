/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.render.modules.imageesp;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PlayerProjectionTest {
    @Test
    void skipsPlayersSurroundingTheCameraButStillProjectsPlayersAhead() {
        final AABB player = new AABB(-0.3, 0, -0.3, 0.3, 1.8, 0.3);
        final Vec3 eye = new Vec3(0, 1.62, 0);
        final Matrix4f projection = new Matrix4f().perspective(1.22F, 16F / 9F, 0.05F, 100F);

        assertNull(PlayerProjection.project(player, projection, eye, 1280, 720));
        assertNotNull(PlayerProjection.project(player.move(0, 0, -3), projection, eye, 1280, 720));
    }
}
