/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.rotation;

import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.RotationRequestEvent.Request;
import best.spectrum.client.module.Module;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Input;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RotationTest {
    private static final Input FORWARD = new Input(true, false, false, false, true, true, true);
    private static final Rotation TARGET = new Rotation(90F, 30F);

    @Test
    void onlyPacketsThatSpecifyADirectionSupplyNewAngles() {
        assertNull(Rotation.fromPacket(new ServerboundMovePlayerPacket.Pos(1, 2, 3, true, false)));
        assertEquals(TARGET, Rotation.fromPacket(new ServerboundMovePlayerPacket.Rot(90, 30, true, false)));
        assertEquals(TARGET, Rotation.fromPacket(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 90, 30)));
        assertEquals(TARGET, Rotation.fromPacket(new ServerboundAcceptTeleportationPacket(1, 1, 2, 3, 90, 30)));
    }

    @Test
    void correctionWrapsYawAcrossTheCameraBoundary() {
        assertEquals(FORWARD, RotationManager.correct(FORWARD, 179F, -179F));
        assertEquals(FORWARD, RotationManager.correct(FORWARD, -179F, 539F));
        assertEquals(RotationManager.correct(FORWARD, 0F, 90F),
                RotationManager.correct(FORWARD, 135F, -135F));
    }

    @Test
    void correctionPreservesJumpAndSneakButOnlySprintsForward() {
        final Input left = new Input(false, false, true, false, true, true, false);
        final Input forwardRight = new Input(true, false, false, true, true, true, true);
        assertEquals(left, RotationManager.correct(FORWARD, 0F, 90F));
        assertEquals(forwardRight, RotationManager.correct(FORWARD, 0F, -45F));
    }

    @Test
    void previousOwnerWinsTiesButHigherPriorityTakesOver() {
        final Module previous = new Module("Previous", "") {};
        final Module challenger = new Module("Challenger", "") {};
        final RotationRequestEvent event = new RotationRequestEvent(null, previous);

        event.request(challenger, TARGET, RotationMode.CAMERA, 1, false, true);
        event.request(previous, TARGET, RotationMode.SILENT, 1, true, false);
        assertSame(previous, event.winner().owner());
        event.request(challenger, TARGET, RotationMode.CAMERA, 2, false, true);
        assertSame(challenger, event.winner().owner());
    }

    @Test
    void movementControllerCanPreserveRawKeysRegardlessOfOrder() {
        final Module owner = new Module("Owner", "") {};
        final RotationRequestEvent event = new RotationRequestEvent(null, null);
        event.request(owner, TARGET, RotationMode.SILENT, 1, true, false);
        event.preserveMovementInput();
        assertFalse(event.winner().movementFix());
        event.request(owner, TARGET, RotationMode.SILENT, 2, true, false);
        assertFalse(event.winner().movementFix());
    }

    @Test
    void discardsMouseMotionOncePerLockChangeAndIgnoresStaleReleases() {
        final RotationManager rotations = new RotationManager();
        final Module first = new Module("First", "") {};
        final Module second = new Module("Second", "") {};
        final List<Boolean> locks = new ArrayList<>();
        rotations.onMouseLockChanged(() -> locks.add(rotations.isMouseLocked()));

        rotations.resolve(new Request(first, TARGET, RotationMode.CAMERA, 0, false, true));
        rotations.resolve(new Request(first, new Rotation(0F, 0F), RotationMode.CAMERA, 0, false, true));
        rotations.resolve(new Request(second, TARGET, RotationMode.CAMERA, 0, false, true));
        rotations.release(first);
        assertTrue(rotations.owns(second));
        assertTrue(rotations.isMouseLocked());

        rotations.resolve(new Request(second, TARGET, RotationMode.CAMERA, 0, false, false));
        rotations.resolve(new Request(second, TARGET, RotationMode.SILENT, 0, true, true));
        assertFalse(rotations.isMouseLocked());
        rotations.release(second);
        assertNull(rotations.owner());
        assertEquals(List.of(true, true, false), locks);
    }
}
