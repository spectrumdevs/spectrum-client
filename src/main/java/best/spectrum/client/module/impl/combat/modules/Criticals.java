/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.event.ClientTickEndEvent;
import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public final class Criticals extends Module {
    private enum Mode {
        VANILLA,
        GRIM
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("The Criticals mode to use")
            .defaultValue(Mode.VANILLA)
            .onChange(this::reset)
            .build();
    private @Nullable PendingAttack pending;
    private @Nullable LocalPlayer attackPlayer;
    private int attackMovementTick;

    public Criticals() {
        super("Criticals", "Use movement packets to make charged melee attacks critical");
        addSettings(mode);
    }

    public boolean deferAttack(LocalPlayer player, Entity target, boolean moduleAttack) {
        if (mode.get() != Mode.GRIM || !(target instanceof LivingEntity living) || !canAttack(player, living)) {
            reset();
            return false;
        }
        if (pending != null && pending.target == target && pending.matches(player)) {
            return !pending.sequence.ready();
        }

        reset();
        if (!player.onGround() || player.getDeltaMovement().y > 0) return false;

        pending = new PendingAttack(player, living, player.getMainHandItem(), moduleAttack,
                new GrimSequence(player.position()));
        return true;
    }

    public boolean sendAttack(LocalPlayer player, Entity target, Packet<?> packet) {
        if (!(target instanceof LivingEntity living) || !canAttack(player, living)) {
            reset();
            return false;
        }
        final Connection connection = player.connection.getConnection();
        if (mode.get() == Mode.VANILLA) {
            if (!player.onGround() || player.getDeltaMovement().y > 0) return false;
            sendVanillaAttack(connection, player.position(), player.horizontalCollision, packet);
            return true;
        }

        final PendingAttack attack = pending;
        if (attack == null) return false;
        if (attack.target != target || !attack.matches(player) || !attack.sequence.ready()) {
            reset();
            return false;
        }

        pending = null;
        attackPlayer = player;
        attackMovementTick = player.tickCount + 1;
        attack.sequence.sendAttack(connection, packet, player.horizontalCollision);
        return true;
    }

    static void sendVanillaAttack(Connection connection, Vec3 position, boolean collision, Packet<?> attack) {
        connection.send(new ServerboundMovePlayerPacket.Pos(position.add(0, 0.0625D, 0), false, collision), null, false);
        connection.send(new ServerboundMovePlayerPacket.Pos(position, false, collision), null, false);
        connection.send(attack);
    }

    private static boolean canAttack(LocalPlayer player, LivingEntity target) {
        return target.isAlive() && target.isAttackable() && !target.isSpectator()
                && player.isAlive() && !player.isSpectator() && !player.isSprinting()
                && !player.isPassenger() && !player.onClimbable() && !player.isInWater() && !player.isInLava()
                && !player.isMobilityRestricted() && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isUsingItem() && !player.isHandsBusy() && player.getMainHandItem().has(DataComponents.WEAPON)
                && player.getAttackStrengthScale(0.5F) > 0.9F;
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onInput(PostHotbarInputEvent event) {
        final PendingAttack attack = pending;
        if (attack == null) return;
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer player = minecraft.player;
        if (!attack.matches(player) || !canAttack(player, attack.target)
                || !attack.moduleAttack && (minecraft.gui.screen() != null || minecraft.gameMode.isDestroying())) {
            reset();
            return;
        }

        // Aura retries through startAttack with its own targeting and cooldown checks.
        if (attack.moduleAttack || !attack.sequence.ready()) return;
        if (!(minecraft.hitResult instanceof EntityHitResult hit) || hit.getEntity() != attack.target) return;

        if (((KeyMappingAccessor) minecraft.options.keyAttack).spectrum$pendingClicks() == 0) {
            event.startAttack().accept(hit);
        }
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onMovement(SendMovementPacketsEvent.Pre event) {
        if (attackPlayer == event.player()) {
            attackPlayer = null;
            if (event.player().tickCount == attackMovementTick) {
                event.cancel();
                return;
            }
        }
        final PendingAttack attack = pending;
        if (attack == null) return;
        final LocalPlayer player = event.player();
        if (event.isCancelled() || attack.sequence.ready() || !attack.matches(player)
                || !canAttack(player, attack.target)) {
            reset();
            return;
        }

        final RotationManager rotations = RotationManager.getInstance();
        attack.sequence.advance(player.connection.getConnection(), rotations.movementYaw(player, player.getYRot()),
                rotations.movementPitch(player, player.getXRot()), player.horizontalCollision);
        event.cancel();
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onTickEnd(ClientTickEndEvent event) {
        if (pending != null && pending.player == event.player() && pending.sequence.ready() && !event.isCancelled()) {
            pending.sequence.holdTickEnd();
            event.cancel();
        }
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        pending = null;
        attackPlayer = null;
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        pending = null;
        attackPlayer = null;
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        final PendingAttack attack = pending;
        pending = null;
        if (attack == null || !attack.sequence.started()) return;
        final LocalPlayer player = attack.player;
        if (Minecraft.getInstance().player != player || !player.connection.getConnection().isConnected()) return;

        final RotationManager rotations = RotationManager.getInstance();
        attack.sequence.restore(player.connection.getConnection(), new ServerboundMovePlayerPacket.PosRot(
                player.position(), rotations.movementYaw(player, player.getYRot()),
                rotations.movementPitch(player, player.getXRot()), player.onGround(), player.horizontalCollision));
    }

    private record PendingAttack(LocalPlayer player, LivingEntity target, ItemStack weapon, boolean moduleAttack,
                                 GrimSequence sequence) {
        boolean matches(LocalPlayer current) {
            return current == player && player.getMainHandItem() == weapon && player.onGround()
                    && player.getDeltaMovement().y <= 0 && sequence.position.equals(player.position());
        }
    }

    static final class GrimSequence {
        private final Vec3 position;
        private int step;
        private boolean tickEnd;
        private ServerboundMovePlayerPacket.@Nullable Pos fall;

        GrimSequence(Vec3 position) {
            this.position = position;
        }

        boolean started() {
            return step > 0;
        }

        boolean ready() {
            return step == 3;
        }

        void advance(Connection connection, float yaw, float pitch, boolean collision) {
            switch (step++) {
                case 0 -> connection.send(new ServerboundMovePlayerPacket.Pos(
                        position.add(0, 0.00015D, 0), true, collision));
                case 1 -> connection.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, false, collision));
                // Hold tick 3 locally: an unrelated flush must not deliver the fall before the attack.
                case 2 -> fall = new ServerboundMovePlayerPacket.Pos(position.add(0, 0.00004D, 0), false, collision);
                default -> throw new IllegalStateException("Grim critical sequence is already ready");
            }
        }

        void holdTickEnd() {
            tickEnd = true;
        }

        void sendAttack(Connection connection, Packet<?> attack, boolean collision) {
            if (!ready() || fall == null) throw new IllegalStateException("Grim critical sequence is not ready");

            connection.send(fall, null, false);
            if (tickEnd) {
                connection.send(ServerboundClientTickEndPacket.INSTANCE, null, false);
            }
            connection.send(attack, null, false);
            connection.send(new ServerboundMovePlayerPacket.Pos(position, true, collision));
        }

        void restore(Connection connection, ServerboundMovePlayerPacket actual) {
            connection.send(actual, null, !tickEnd);
            if (tickEnd) {
                connection.send(ServerboundClientTickEndPacket.INSTANCE);
            }
        }
    }
}
