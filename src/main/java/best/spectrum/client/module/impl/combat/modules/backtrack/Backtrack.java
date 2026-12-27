/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TickEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.event.WorldRenderEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.color.Rgba;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.WALL_REACH;
import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.boxAt;
import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.exposed;
import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.hitBox;
import static best.spectrum.client.module.impl.combat.modules.backtrack.BacktrackTargeting.inBand;

public final class Backtrack extends Module {
    private enum TargetMode { ATTACK, RANGE }

    private static final long ATTACK_WINDOW_MS = 1000;
    private static final long RANGE_GRACE_MS = 200;
    private static final double RELEASE_MARGIN = 0.05;
    private static final int CORRECTION_COOLDOWN = 20;

    private final IntSetting delay = IntSetting.builder("delay")
            .description("Maximum delay for movement updates in milliseconds")
            .defaultValue(150).bounds(0, 1000).unit("ms").onChange(() -> release(0)).build();
    private final FloatSetting minDistance = FloatSetting.builder("min-distance")
            .description("Minimum target distance in blocks")
            .defaultValue(1F).bounds(0F, 8F).build();
    private final FloatSetting maxDistance = FloatSetting.builder("max-distance")
            .description("Maximum target distance in blocks")
            .defaultValue(4F).bounds(1F, 8F).build();
    private final EnumSetting<TargetMode> targetMode = EnumSetting.builder("target-mode", TargetMode.class)
            .description("Last attacked player or nearest player in range")
            .defaultValue(TargetMode.ATTACK).onChange(() -> forgetTarget(0)).build();
    private final IntSetting cooldown = IntSetting.builder("cooldown")
            .description("Delay in ticks before tracking resumes").defaultValue(5).bounds(0, 40).build();
    private final BooleanSetting weaponsOnly = BooleanSetting.builder("weapons-only")
            .description("Only while holding a sword or axe").defaultValue(true).build();
    private final BooleanSetting mouseDown = BooleanSetting.builder("mouse-down")
            .displayName("Require Attack Key")
            .description("Only while holding the attack key").build();
    private final BooleanSetting disableOnHit = BooleanSetting.builder("disable-on-hit")
            .displayName("Release on Hit")
            .description("Immediate release of delayed movement when you take damage").defaultValue(true).build();
    private final BooleanSetting teams = BooleanSetting.builder("teams")
            .displayName("Ignore Teammates")
            .description("Only players outside your team").defaultValue(true).build();
    private final BooleanSetting walls = BooleanSetting.builder("walls")
            .displayName("Track Behind Walls")
            .description("Brief tracking behind cover").build();

    private final BooleanSetting showPosition = BooleanSetting.builder("show-position")
            .description("Ghost at the target's latest position").defaultValue(true).build();
    private final BooleanSetting filled = BooleanSetting.builder("filled")
            .displayName("Fill Ghost")
            .description("Color inside the ghost outline")
            .defaultValue(true).visibleWhen(showPosition::get).build();
    private final ColorSetting fillColor = ColorSetting.builder("fill-color")
            .description("Ghost fill color")
            .defaultValue(Rgba.fromArgb(0x3fff3c3c)).visibleWhen(() -> showPosition.get() && filled.get()).build();
    private final ColorSetting outlineColor = ColorSetting.builder("outline-color")
            .description("Ghost outline color")
            .defaultValue(Rgba.fromArgb(0xb4ff3c3c)).visibleWhen(showPosition::get).build();

    private @Nullable Player target;
    private @Nullable Hold hold;
    private long attackUntil;
    private int cooldownLeft;
    private int lastHurt;
    private @Nullable Packet<?> replaying;

    public Backtrack() {
        super("Backtrack", "Delay updates to an opponent's position");
        addSettings(delay, minDistance, maxDistance, targetMode, cooldown, weaponsOnly, mouseDown,
                disableOnHit, teams, walls);
        addRenderSettings(showPosition, filled, fillColor, outlineColor);
    }

    @Override
    public String hudSuffix() {
        final String limit = delay.get() + "ms";
        return hold == null ? limit : hold.buffer.delayAt(Util.getMillis()) + "/" + limit;
    }

    // Both game-mode attacks and direct attacks send this packet. Observe it once after cancellation checks.
    public void noteAttack(@Nullable Entity entity) {
        if (targetMode.get() != TargetMode.ATTACK || !(entity instanceof Player player)) return;
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !BacktrackTargeting.valid(minecraft, player, teams.get())) return;

        setTarget(player);
        final long now = Util.getMillis();
        attackUntil = now + ATTACK_WINDOW_MS;
        if (hold != null) {
            hold.releaseDue(now);
            hold.updateDeadline(now);
        }
    }

    @Subscribe
    private void onTick(TickEvent.Pre event) {
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer self = minecraft.player;
        if (self == null || minecraft.level == null) {
            reset();
            return;
        }
        if (cooldownLeft > 0) {
            cooldownLeft--;
        }
        final boolean hit = disableOnHit.get() && self.hurtTime > lastHurt;
        lastHurt = self.hurtTime;
        if (hit || delay.get() == 0 || BacktrackTargeting.unavailable(minecraft, weaponsOnly.get(), mouseDown.get())) {
            if (hold != null) {
                release(hit ? cooldown.get() : 0);
            }
            return;
        }
        if (cooldownLeft > 0) return;

        final long now = Util.getMillis();
        final Vec3 eye = self.getEyePosition();
        final Player player = selectTarget(minecraft, eye, now);
        setTarget(player);
        if (player == null || cooldownLeft > 0) return;

        final double distance = Math.sqrt(hitBox(player).distanceToSqr(eye));
        if (hold != null) {
            hold.tick(self, eye, distance, now);
        } else if (inBand(distance, minDistance.get(), maxDistance.get())) {
            final Vec3 reported = player.getClientPosition();
            // A stationary opponent qualifies, but never start by hiding movement toward us.
            if (Math.sqrt(boxAt(player, reported).distanceToSqr(eye)) + RELEASE_MARGIN >= distance) {
                hold = new Hold(self.connection, player, reported, now);
            }
        }
    }

    private @Nullable Player selectTarget(Minecraft minecraft, Vec3 eye, long now) {
        if (targetMode.get() == TargetMode.RANGE) {
            final Player closest = BacktrackTargeting.nearest(minecraft, eye, minDistance.get(), maxDistance.get(),
                    teams.get());
            // Only a player already being held can use the range grace period.
            if (closest != null || hold == null) return closest;
        } else if (now >= attackUntil) {
            return null;
        }
        if (target == null || minecraft.level.getEntity(target.getId()) != target) return null;
        return BacktrackTargeting.valid(minecraft, target, teams.get()) ? target : null;
    }

    private void setTarget(@Nullable Player player) {
        if (player == target) return;
        if (hold != null) {
            release(player == null ? 0 : cooldown.get());
        }
        target = player;
    }

    /** Returns true only for movement taken over by the current hold. */
    public boolean receive(ClientPacketListener listener, Packet<ClientGamePacketListener> packet) {
        if (packet == replaying) return false;
        final Minecraft minecraft = Minecraft.getInstance();
        final LocalPlayer self = minecraft.player;
        if (self == null || listener != self.connection || minecraft.level == null) return false;

        if (packet instanceof ClientboundRespawnPacket) {
            forgetTarget(CORRECTION_COOLDOWN);
        } else if (packet instanceof ClientboundRemoveEntitiesPacket remove
                && target != null && remove.entityIds().contains(target.getId())) {
            forgetTarget(cooldown.get());
        } else if (packet instanceof ClientboundPlayerPositionPacket) {
            release(Math.max(cooldown.get(), CORRECTION_COOLDOWN));
        } else if (interruptsHold(packet, self)) {
            release(cooldown.get());
        } else if (hold != null && hold.matches(packet)) {
            return hold.enqueue(packet);
        }
        return false;
    }

    private boolean interruptsHold(Packet<?> packet, LocalPlayer self) {
        if (packet instanceof ClientboundExplodePacket) return true;
        if (packet instanceof ClientboundSetEntityMotionPacket motion) return motion.id() == self.getId();
        if (packet instanceof ClientboundAddEntityMotionPacket impulse) return impulse.id() == self.getId();
        if (hold == null || !disableOnHit.get()) return false;

        return switch (packet) {
            case ClientboundDamageEventPacket damage -> damage.entityId() == self.getId();
            case ClientboundHurtAnimationPacket hurt -> hurt.id() == self.getId();
            case ClientboundSetHealthPacket health -> health.getHealth() < self.getHealth();
            case ClientboundEntityEventPacket status -> status.getEventId() == 2 && status.getEntity(self.level()) == self;
            default -> false;
        };
    }

    private void release(int ticks) {
        final Hold previous = hold;
        hold = null;
        cooldownLeft = Math.max(cooldownLeft, ticks);
        if (previous != null && previous.isCurrent()) {
            previous.buffer.flush(previous::apply);
        }
    }

    private void forgetTarget(int ticks) {
        release(ticks);
        target = null;
        attackUntil = 0;
    }

    @Override
    protected void onEnable() {
        reset();
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.player != null) {
            lastHurt = minecraft.player.hurtTime;
        }
    }

    @Override
    protected void onDisable() {
        forgetTarget(0);
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        reset();
    }

    private void reset() {
        hold = null;
        target = null;
        attackUntil = 0;
        cooldownLeft = 0;
        lastHurt = 0;
    }

    @Subscribe
    private void onRender(WorldRenderEvent event) {
        if (!showPosition.get() || hold == null || !hold.isCurrent()) return;
        hold.ghost.render(event, hold.player, filled.get() ? fillColor.get().argb() : 0, outlineColor.get().argb());
    }

    private final class Hold {
        private final ClientPacketListener listener;
        private final Player player;
        private final BacktrackBuffer buffer;
        private final BacktrackGhost ghost;
        private long rangeUntil = Long.MAX_VALUE;
        private boolean atWall;

        private Hold(ClientPacketListener listener, Player player, Vec3 reported, long now) {
            this.listener = listener;
            this.player = player;
            buffer = new BacktrackBuffer(reported, player.getPositionCodec().getBase(), now, delay.get());
            ghost = new BacktrackGhost(reported);
            updateDeadline(now);
        }

        private boolean isCurrent() {
            // The same numeric ID may belong to a different player after removal or a world change.
            return listener.isAcceptingMessages() && listener.getLevel() == player.level()
                    && player.level().getEntity(player.getId()) == player;
        }

        private boolean matches(Packet<?> packet) {
            final int id = player.getId();
            return switch (packet) {
                case ClientboundMoveEntityPacket move -> move.getEntity(player.level()) == player;
                case ClientboundEntityPositionSyncPacket sync -> sync.id() == id && isCurrent();
                case ClientboundTeleportEntityPacket teleport -> teleport.id() == id && isCurrent();
                default -> false;
            };
        }

        private boolean enqueue(Packet<ClientGamePacketListener> packet) {
            if (buffer.isFull()) {
                release(cooldown.get());
                return false;
            }
            final long now = Util.getMillis();
            buffer.add(packet, now);
            if (!atWall) {
                releaseDue(now);
            }
            return true;
        }

        private void updateDeadline(long now) {
            final long limit = targetMode.get() == TargetMode.ATTACK ? attackUntil : Long.MAX_VALUE;
            buffer.setDeadline(Math.min(limit, rangeUntil), now);
        }

        private void tick(LocalPlayer self, Vec3 eye, double distance, long now) {
            ghost.update(buffer.latestPosition());
            final boolean inRange = inBand(distance, minDistance.get(), maxDistance.get());
            if (inRange && rangeUntil != Long.MAX_VALUE) {
                releaseDue(now);
                rangeUntil = Long.MAX_VALUE;
                updateDeadline(now);
            } else if (!inRange && rangeUntil == Long.MAX_VALUE) {
                rangeUntil = now + RANGE_GRACE_MS;
                updateDeadline(now);
            } else if (now >= rangeUntil) {
                release(cooldown.get());
                return;
            }

            if (buffer.isEmpty() && !atWall) return;
            final AABB latest = boxAt(player, buffer.latestPosition());
            if (walls.get() && !buffer.isEmpty() && distance <= WALL_REACH
                    && exposed(self, hitBox(player), eye, true) && !exposed(self, latest, eye, false)) {
                atWall = true;
                if (!buffer.hasReadyPacket(now)) return;
            }
            final double frozen = Math.sqrt(boxAt(player, player.getClientPosition()).distanceToSqr(eye));
            if (atWall || Math.sqrt(latest.distanceToSqr(eye)) + RELEASE_MARGIN < frozen) {
                release(cooldown.get());
            } else {
                releaseDue(now);
            }
        }

        private void releaseDue(long now) {
            Packet<ClientGamePacketListener> packet;
            while ((packet = buffer.pollReady(now)) != null) {
                apply(packet);
            }
        }

        private void apply(Packet<ClientGamePacketListener> packet) {
            if (!isCurrent()) return;
            replaying = packet;
            try {
                packet.handle(listener);
            } catch (Exception failure) {
                listener.onPacketError(packet, failure);
            } finally {
                replaying = null;
            }
        }
    }
}
