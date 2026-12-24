/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.network.protocol.game.VecDelta.Stepped.DeltaStep;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BacktrackBufferTest {
    private final BacktrackBuffer buffer = new BacktrackBuffer(Vec3.ZERO, Vec3.ZERO, 0, 200);
    private final ClientboundMoveEntityPacket move = new ClientboundMoveEntityPacket.Pos(
            7, new VecDelta.Linear((short) 2048, (short) 0, (short) -1024), true);
    private final ClientboundMoveEntityPacket turn = new ClientboundMoveEntityPacket.Rot(7, (byte) 5, (byte) 0, true);

    @Test
    void capturesTheSmoothDelayWhenEachMoveArrives() {
        assertEquals(0, buffer.delayAt(0));
        assertEquals(31, buffer.delayAt(125));
        assertEquals(100, buffer.delayAt(250));
        assertEquals(169, buffer.delayAt(375));
        assertEquals(200, buffer.delayAt(500));

        buffer.add(move, 250);
        assertNull(buffer.pollReady(349));
        assertSame(move, buffer.pollReady(350));
        buffer.add(turn, 500);
        assertFalse(buffer.hasReadyPacket(699));
        assertSame(turn, buffer.pollReady(700));
        assertTrue(buffer.isEmpty());
    }

    @Test
    void acceleratesBeforeExpiryAndRebuildsFromTheReducedDelayOnRenewal() {
        buffer.setDeadline(1000, 0);
        buffer.add(move, 750);
        assertNull(buffer.pollReady(874));
        assertSame(move, buffer.pollReady(875));
        buffer.add(turn, 900);
        assertEquals(50, buffer.delayAt(950));
        assertSame(turn, buffer.pollReady(950));

        buffer.setDeadline(1950, 950);
        assertEquals(50, buffer.delayAt(950));
        assertEquals(125, buffer.delayAt(1200));
        assertEquals(200, buffer.delayAt(1450));
        buffer.setDeadline(1650, 1450);
        assertEquals(0, buffer.delayAt(1650));
    }

    @Test
    void mirrorsSteppedAndAbsoluteUpdatesWithoutRewindingOnReplay() {
        final Vec3 start = new Vec3(5, 65.123, 8);
        final ClientboundEntityPositionSyncPacket sync = new ClientboundEntityPositionSyncPacket(
                7, PositionPath.of(start), 0, 0, 0, true);
        final VecDelta steps = new VecDelta.Stepped(List.of(
                new DeltaStep((short) 2048, (short) 0, (short) 1024, 1),
                new DeltaStep((short) 1024, (short) 0, (short) 1024, 2)), true);
        final ClientboundMoveEntityPacket stepped = new ClientboundMoveEntityPacket.PosRot(
                7, steps, (byte) 3, (byte) 4, true);

        buffer.add(move, 500);
        buffer.add(sync, 550);
        buffer.add(stepped, 600);
        buffer.add(turn, 650);
        assertEquals(start.add(.75, 0, .5), buffer.latestPosition());
        assertSame(move, buffer.pollReady(700));
        assertSame(sync, buffer.pollReady(750));
        buffer.add(move, 760);
        assertEquals(start.add(1.25, 0, .25), buffer.latestPosition());

        final List<Packet<ClientGamePacketListener>> replayed = new ArrayList<>();
        buffer.flush(replayed::add);
        assertEquals(List.of(stepped, turn, move), replayed);
        assertTrue(buffer.isEmpty());
    }

    @Test
    void resolvesRelativeTeleportsAgainstTheLatestTargetAndMovesAgainstTheCodec() {
        final BacktrackBuffer held = new BacktrackBuffer(new Vec3(3, 5, 7), new Vec3(10, 20, 30), 0, 200);
        final PositionMoveRotation change = new PositionMoveRotation(new Vec3(1, 50, -2), Vec3.ZERO, 0, 0);
        final ClientboundTeleportEntityPacket teleport = new ClientboundTeleportEntityPacket(
                7, change, Set.of(Relative.X, Relative.Z), true);
        held.add(teleport, 500);
        held.add(teleport, 550);
        assertEquals(new Vec3(5, 50, 3), held.latestPosition());
        held.add(move, 600);
        assertEquals(new Vec3(10.5, 20, 29.75), held.latestPosition());
    }

    @Test
    void signalsCapacityBeforeAcceptingAnotherPacket() {
        for (int i = 0; i < 4096; i++) {
            assertFalse(buffer.isFull());
            buffer.add(turn, 500);
        }
        assertTrue(buffer.isFull());
        assertSame(turn, buffer.pollReady(700));
        assertFalse(buffer.isFull());
    }
}
