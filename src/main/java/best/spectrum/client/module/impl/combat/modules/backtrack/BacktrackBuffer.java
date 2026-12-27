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
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.function.Consumer;

final class BacktrackBuffer {
    private static final int QUEUE_LIMIT = 4096;
    private static final int BUILDUP_MS = 500;

    private final ArrayDeque<HeldPacket> queue = new ArrayDeque<>();
    private final VecDeltaCodec codec = new VecDeltaCodec();
    private final int maxDelay;
    private Vec3 latest;
    private long startedAt;
    private int startDelay;
    private long deadline = Long.MAX_VALUE;

    BacktrackBuffer(Vec3 reported, Vec3 codecBase, long startedAt, int maxDelay) {
        latest = reported;
        codec.setBase(codecBase);
        this.startedAt = startedAt;
        this.maxDelay = maxDelay;
    }

    Vec3 latestPosition() {
        return latest;
    }

    boolean isEmpty() {
        return queue.isEmpty();
    }

    boolean isFull() {
        return queue.size() >= QUEUE_LIMIT;
    }

    int delayAt(long now) {
        return (int) Math.min(buildup(now), remaining(now));
    }

    private int buildup(long now) {
        final double t = Math.clamp((now - startedAt) / (double) BUILDUP_MS, 0, 1);
        return startDelay + (int) Math.round((maxDelay - startDelay) * t * t * (3 - 2 * t));
    }

    private long remaining(long now) {
        return deadline == Long.MAX_VALUE ? Long.MAX_VALUE : Math.max(0, deadline - now);
    }

    void setDeadline(long deadline, long now) {
        // Renewing a hold during catch-up must resume from the reduced delay.
        if (deadline > this.deadline && remaining(now) < buildup(now)) {
            startDelay = (int) remaining(now);
            startedAt = now;
        }
        this.deadline = deadline;
    }

    void add(Packet<ClientGamePacketListener> packet, long receivedAt) {
        // Mirror vanilla on a private codec so replay alone advances the actual entity.
        if (packet instanceof ClientboundMoveEntityPacket move && move.hasPosition()) {
            latest = move.getPositionDelta().decode(codec).endPosition();
            codec.setBase(latest);
        } else if (packet instanceof ClientboundEntityPositionSyncPacket sync) {
            latest = sync.position().endPosition();
            codec.setBase(latest);
        } else if (packet instanceof ClientboundTeleportEntityPacket teleport) {
            // Vanilla resolves teleports against the interpolation target and retains the delta base.
            final PositionMoveRotation base = new PositionMoveRotation(latest, Vec3.ZERO, 0, 0);
            latest = PositionMoveRotation.calculateAbsolute(base, teleport.change(), teleport.relatives()).position();
        }
        queue.addLast(new HeldPacket(packet, receivedAt, delayAt(receivedAt)));
    }

    boolean hasReadyPacket(long now) {
        // The ramp cannot postpone a packet, but an approaching deadline can release it sooner.
        final HeldPacket head = queue.peekFirst();
        return head != null && now - head.receivedAt >= Math.min(head.delay, remaining(now));
    }

    @Nullable Packet<ClientGamePacketListener> pollReady(long now) {
        return hasReadyPacket(now) ? queue.removeFirst().packet : null;
    }

    void flush(Consumer<Packet<ClientGamePacketListener>> apply) {
        while (!queue.isEmpty()) {
            apply.accept(queue.removeFirst().packet);
        }
    }

    private record HeldPacket(Packet<ClientGamePacketListener> packet, long receivedAt, int delay) {
    }
}
