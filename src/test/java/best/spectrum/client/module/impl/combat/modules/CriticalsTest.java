/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.module.setting.EnumSetting;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CriticalsTest {
    @Test
    void vanillaIsTheDefaultAndGrimRemainsSelectable() {
        final Criticals criticals = new Criticals();
        final EnumSetting<?> mode = (EnumSetting<?>) criticals.groups().stream()
                .flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals("mode")).findFirst().orElseThrow();

        assertEquals("VANILLA", mode.get().name());
        selectGrim(mode);
        assertEquals("GRIM", mode.get().name());
    }

    @Test
    void vanillaSendsThePacketHopAndAttackImmediatelyInOneFlush() {
        final RecordingConnection connection = new RecordingConnection();
        final Vec3 position = new Vec3(4.5D, 64D, -2.5D);
        final Packet<?> attack = new ServerboundAttackPacket(37);

        Criticals.sendVanillaAttack(connection, position, true, attack);

        assertEquals(1, connection.batches.size());
        final List<Packet<?>> batch = connection.batches.getFirst();
        assertEquals(3, batch.size());
        assertPosition(batch.get(0), position.add(0, 0.0625D, 0), false, true);
        assertPosition(batch.get(1), position, false, true);
        assertSame(attack, batch.get(2));
    }

    @Test
    void grimFollowsTheFourTicksAndHoldsTheFallThroughUnrelatedFlushes() {
        final RecordingConnection connection = new RecordingConnection();
        final Vec3 position = new Vec3(0.5D, -60D, 0.5D);
        final Criticals.GrimSequence sequence = new Criticals.GrimSequence(position);
        assertFalse(sequence.started());
        assertFalse(sequence.ready());

        sequence.advance(connection, -90F, 10F, false);
        assertTrue(sequence.started());
        assertFalse(sequence.ready());
        assertPosition(connection.batches.getFirst().getFirst(), position.add(0, 0.00015D, 0), true, false);
        connection.send(ServerboundClientTickEndPacket.INSTANCE);

        sequence.advance(connection, -90.2F, 11F, false);
        assertFalse(sequence.ready());
        final ServerboundMovePlayerPacket.Rot look = assertInstanceOf(ServerboundMovePlayerPacket.Rot.class,
                connection.batches.get(2).getFirst());
        assertFalse(look.hasPosition());
        assertFalse(look.isOnGround());
        assertEquals(-90.2F, look.getYRot(0F));
        assertEquals(11F, look.getXRot(0F));
        connection.send(ServerboundClientTickEndPacket.INSTANCE);

        sequence.advance(connection, -90.2F, 11F, false);
        sequence.holdTickEnd();
        assertTrue(sequence.ready());
        assertTrue(connection.queued.isEmpty());
        assertEquals(4, connection.batches.size());
        connection.flushChannel();
        assertEquals(4, connection.batches.size());

        final Packet<?> attack = new ServerboundAttackPacket(37);
        sequence.sendAttack(connection, attack, false);
        assertEquals(5, connection.batches.size());
        final List<Packet<?>> batch = connection.batches.getLast();
        assertEquals(4, batch.size());
        assertPosition(batch.get(0), position.add(0, 0.00004D, 0), false, false);
        assertSame(ServerboundClientTickEndPacket.INSTANCE, batch.get(1));
        assertSame(attack, batch.get(2));
        assertPosition(batch.get(3), position, true, false);
    }

    @Test
    void grimDoesNotInventTickEndsForOlderProtocols() {
        final RecordingConnection connection = new RecordingConnection();
        final Criticals.GrimSequence sequence = prepare(connection);
        final Packet<?> attack = new ServerboundAttackPacket(37);

        sequence.sendAttack(connection, attack, true);

        final List<Packet<?>> batch = connection.batches.getLast();
        assertEquals(3, batch.size());
        assertSame(attack, batch.get(1));
        assertPosition(batch.get(2), Vec3.ZERO, true, true);
    }

    @Test
    void abortingGrimRestoresTheActualPoseAndHeldTickEndWithoutSendingTheFallOrAttack() {
        final RecordingConnection connection = new RecordingConnection();
        final Criticals.GrimSequence sequence = prepare(connection);
        sequence.holdTickEnd();
        final ServerboundMovePlayerPacket actual = new ServerboundMovePlayerPacket.PosRot(
                new Vec3(1D, 2D, 3D), 4F, 5F, false, true);

        sequence.restore(connection, actual);

        assertEquals(List.of(actual, ServerboundClientTickEndPacket.INSTANCE), connection.batches.getLast());
        assertTrue(connection.queued.isEmpty());
    }

    @Test
    void abortingGrimBeforeTheHeldTickRestoresImmediately() {
        final RecordingConnection connection = new RecordingConnection();
        final Criticals.GrimSequence sequence = new Criticals.GrimSequence(Vec3.ZERO);
        sequence.advance(connection, 0F, 0F, false);
        final ServerboundMovePlayerPacket actual = new ServerboundMovePlayerPacket.Pos(Vec3.ZERO, true, false);

        sequence.restore(connection, actual);

        assertEquals(List.of(actual), connection.batches.getLast());
    }

    @Test
    void grimCannotSendAnAttackBeforeTheFallIsReady() {
        final RecordingConnection connection = new RecordingConnection();
        final Criticals.GrimSequence sequence = new Criticals.GrimSequence(Vec3.ZERO);
        assertThrows(IllegalStateException.class, () -> sequence.sendAttack(connection, new ServerboundAttackPacket(37), false));
        assertTrue(connection.batches.isEmpty());
    }

    private static Criticals.GrimSequence prepare(RecordingConnection connection) {
        final Criticals.GrimSequence sequence = new Criticals.GrimSequence(Vec3.ZERO);
        for (int tick = 0; tick < 3; tick++) {
            sequence.advance(connection, 0F, 0F, false);
        }
        return sequence;
    }

    private static void assertPosition(Packet<?> packet, Vec3 position, boolean onGround, boolean collision) {
        final ServerboundMovePlayerPacket.Pos movement = assertInstanceOf(ServerboundMovePlayerPacket.Pos.class, packet);
        assertEquals(position.x, movement.getX(0D));
        assertEquals(position.y, movement.getY(0D));
        assertEquals(position.z, movement.getZ(0D));
        assertEquals(onGround, movement.isOnGround());
        assertEquals(collision, movement.horizontalCollision());
    }

    private static <E extends Enum<E>> void selectGrim(EnumSetting<E> mode) {
        mode.set(Enum.valueOf(mode.get().getDeclaringClass(), "GRIM"));
    }

    private static final class RecordingConnection extends Connection {
        private final List<Packet<?>> queued = new ArrayList<>();
        private final List<List<Packet<?>>> batches = new ArrayList<>();

        RecordingConnection() {
            super(PacketFlow.CLIENTBOUND);
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
            queued.add(packet);
            if (flush) {
                flushChannel();
            }
        }

        @Override
        public void flushChannel() {
            if (queued.isEmpty()) return;
            batches.add(List.copyOf(queued));
            queued.clear();
        }
    }
}
