/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.clutch;

import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.PlacementRequestEvent.Turn;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.placement.Placement;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.placement.PlacementManager.Aim;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public final class Clutch extends Module {
    private final BooleanSetting sneakOnly = BooleanSetting.builder("sneak-only")
            .description("Only catch falls while holding sneak")
            .defaultValue(false)
            .build();
    private final BooleanSetting voidOnly = BooleanSetting.builder("void-only")
            .description("Only catch falls with no solid ground below the predicted landing")
            .build();
    private final DoubleSetting minimumDrop = DoubleSetting.builder("minimum-fall-distance")
            .description("Catch drops deeper than this many blocks")
            .defaultValue(0D).bounds(0D, 10D).step(0.1D).precision(1).unit(" blocks")
            .visibleWhen(() -> !voidOnly.get())
            .build();
    private final EnumSetting<Mode> swap = HotbarManager.swapSetting(Mode.NORMAL, this::reset);
    private final IntSetting delay = IntSetting.builder("place-delay")
            .description("Extra ticks between placement attempts")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .build();
    private final BooleanSetting pauseConflicts = BooleanSetting.builder("disable-conflicting-modules")
            .description("Pause competing aim during a catch and for five ticks afterward")
            .defaultValue(true)
            .build();
    private final BooleanSetting movementFix = BooleanSetting.builder("movement-fix")
            .description("Keep movement relative to your camera while aiming")
            .defaultValue(true)
            .build();
    private final DoubleSetting turnSpeed = DoubleSetting.builder("turn-speed")
            .description("Maximum silent turn per tick")
            .defaultValue(90D).bounds(1D, 180D).step(1D).precision(0).unit("°")
            .build();

    private int nextClick;
    private int takeoffY = Integer.MAX_VALUE;

    public Clutch() {
        super("Clutch", "Catch falls by extending nearby blocks under your feet");
        addSettings(sneakOnly, voidOnly, minimumDrop, swap, delay, pauseConflicts, movementFix, turnSpeed);
    }

    @Subscribe(phase = EventPhase.LATE)
    private void onPlacement(PlacementRequestEvent event) {
        final Minecraft minecraft = Minecraft.getInstance();
        final LocalPlayer player = event.player();
        if (player.onGround()) {
            takeoffY = Mth.ceil(player.getY());
            // A silent turn here would also redirect vanilla's sprint-jump impulse.
            if (minecraft.options.keyJump.isDown()) {
                PlacementManager.getInstance().release(this);
                return;
            }
        }
        if (event.winner() != null || !canCatch(minecraft, player)) return;
        final Placement placement = plan(player, true);
        if (placement == null) return;

        final boolean pause = pauseConflicts.get();
        final Turn turn = new Turn(Aim.SILENT, pause ? 1 : -1, movementFix.get(), turnSpeed.get(), pause ? 5 : 0);
        event.request(new PlacementRequestEvent.Request(this, placement, player.blockInteractionRange(),
                swap.get(), true, turn, moved -> plan(moved, false)));
    }

    private boolean canCatch(Minecraft minecraft, LocalPlayer player) {
        return PlacementManager.canUse(minecraft, player) && (!sneakOnly.get() || minecraft.options.keyShift.isDown())
                && !pressed(minecraft.options.keyAttack) && !pressed(minecraft.options.keyUse)
                && !player.isInWater() && !player.isInLava() && !player.onClimbable() && !player.isInPowderSnow;
    }

    private static boolean pressed(KeyMapping key) {
        return key.isDown() || ((KeyMappingAccessor) key).spectrum$pendingClicks() > 0;
    }

    private @Nullable Placement plan(LocalPlayer player, boolean anticipate) {
        final Inventory inventory = player.getInventory();
        final int slot = HotbarManager.find(inventory, swap.get(), stack ->
                catchBlock(stack.getItem(), player.level(), player.blockPosition())
                        && !player.getCooldowns().isOnCooldown(stack)
                        && stack.isItemEnabled(player.level().enabledFeatures()), false);
        if (slot < 0) return null;

        final float yaw = RotationManager.getInstance().movementYaw(player, player.getYRot());
        final Vec3 input = new Vec3(player.xxa, 0, player.zza).yRot(-yaw * Mth.DEG_TO_RAD);
        final Vec3 ground = input.scale(player.getSpeed());
        final Vec3 air = input.scale(player.isSprinting() ? 0.026 : 0.02);
        final Vec3 velocity = player.getDeltaMovement();
        final Vec3 eye = player.getEyePosition();
        final Vec3 nextEye = anticipate ? eye.add(velocity).add(player.onGround() ? ground : air) : eye;
        final ClutchPlanner planner = new ClutchPlanner(player.level(), eye, player.getBoundingBox(),
                player.blockInteractionRange(), delay.get(), voidOnly.get(), minimumDrop.get(), takeoffY,
                ground, air, nextEye);
        final BlockHitResult hit = planner.find(velocity, player.onGround(), player.getGravity(),
                Math.max(0, nextClick - player.tickCount));
        if (hit == null) return null;
        final BlockPos target = hit.getBlockPos().relative(hit.getDirection());
        return new Placement(target, hit.getLocation(), hit.getDirection(), inventory.getItem(slot).getItem(), slot, nextEye);
    }

    static boolean catchBlock(Item candidate, BlockGetter world, BlockPos pos) {
        if (!(candidate instanceof BlockItem item) || item.getBlock() instanceof FallingBlock) return false;
        final BlockState state = item.getBlock().defaultBlockState();
        return !state.hasBlockEntity() && state.isCollisionShapeFullBlock(world, pos)
                && (!(world instanceof Level level) || state.getMenuProvider(level, pos) == null);
    }

    @Subscribe
    private void onInput(PostHotbarInputEvent event) {
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer player = minecraft.player;
        if (!PlacementManager.getInstance().controls(this) || player.tickCount < nextClick
                || !canCatch(minecraft, player)) return;
        if (PlacementManager.getInstance().place(this, minecraft) != PlacementManager.Result.DEFERRED) {
            nextClick = player.tickCount + delay.get() + 1;
        }
    }

    @Subscribe
    private void onTeleport(TeleportEvent event) {
        reset();
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        reset();
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        nextClick = 0;
        takeoffY = Integer.MAX_VALUE;
        PlacementManager.getInstance().release(this);
    }
}
