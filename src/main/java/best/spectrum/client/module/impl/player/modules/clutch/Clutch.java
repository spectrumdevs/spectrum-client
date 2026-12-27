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
import best.spectrum.client.module.impl.player.modules.clutch.ClutchPlanner.Motion;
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
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

public final class Clutch extends Module {
    private final BooleanSetting sneakOnly = BooleanSetting.builder("sneak-only")
            .description("Only while holding the sneak key")
            .defaultValue(false)
            .build();
    private final BooleanSetting voidOnly = BooleanSetting.builder("void-only")
            .description("Only over drops with no solid ground below")
            .build();
    private final DoubleSetting minimumDrop = DoubleSetting.builder("minimum-fall-distance")
            .displayName("Min Fall Distance")
            .description("Minimum drop in blocks")
            .defaultValue(0D).bounds(0D, 10D).step(0.1D).precision(1).unit(" blocks")
            .visibleWhen(() -> !voidOnly.get())
            .build();
    private final EnumSetting<Mode> swap = HotbarManager.swapSetting(Mode.NORMAL, this::reset);
    private final IntSetting delay = IntSetting.builder("place-delay")
            .description("Extra ticks between placement attempts")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .build();
    private final BooleanSetting pauseConflicts = BooleanSetting.builder("disable-conflicting-modules")
            .displayName("Pause Aim Modules")
            .description("Priority over other aiming modules during and shortly after a catch")
            .defaultValue(true)
            .build();
    private final BooleanSetting movementFix = BooleanSetting.builder("movement-fix")
            .description("Movement relative to your camera while aiming")
            .defaultValue(true)
            .build();
    private final DoubleSetting turnSpeed = DoubleSetting.builder("turn-speed")
            .description("Maximum turn in degrees per tick")
            .defaultValue(90D).bounds(1D, 180D).step(1D).precision(0).unit("°")
            .build();

    private int nextClick;
    private int takeoffY = Integer.MAX_VALUE;

    public Clutch() {
        super("Clutch", "Place blocks beneath you to catch a fall");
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
        if (event.winner() != null) return;
        if (!canCatch(minecraft, player)) {
            PlacementManager.getInstance().release(this);
            return;
        }
        final Placement placement = plan(player);
        if (placement == null) return;

        final boolean pause = pauseConflicts.get();
        final Turn turn = new Turn(Aim.SILENT, pause ? 1 : -1, movementFix.get(), turnSpeed.get(), pause ? 5 : 0);
        event.request(new PlacementRequestEvent.Request(this, placement, player.blockInteractionRange(),
                swap.get(), true, turn, null));
    }

    private boolean canCatch(Minecraft minecraft, LocalPlayer player) {
        return PlacementManager.canUse(minecraft, player) && (!sneakOnly.get() || minecraft.options.keyShift.isDown())
                && !pressed(minecraft.options.keyAttack) && !pressed(minecraft.options.keyUse)
                && !pressed(minecraft.options.keySwapOffhand) && !pressed(minecraft.options.keyDrop)
                && !player.isInWater() && !player.isInLava() && !player.onClimbable() && !player.isInPowderSnow;
    }

    private static boolean pressed(KeyMapping key) {
        return key.isDown() || ((KeyMappingAccessor) key).spectrum$pendingClicks() > 0;
    }

    private @Nullable Placement plan(LocalPlayer player) {
        final Inventory inventory = player.getInventory();
        final Predicate<ItemStack> usable = stack ->
                catchBlock(stack.getItem(), player.level(), player.blockPosition())
                        && !player.getCooldowns().isOnCooldown(stack)
                        && stack.isItemEnabled(player.level().enabledFeatures());
        final int slot = blockSlot(inventory, swap.get(), usable, PlacementManager.canUseOffhand(player));
        if (slot < 0) return null;

        final Motion motion = motion(player);
        final ClutchPlanner planner = new ClutchPlanner(player.level(), player.getEyePosition(), player.getBoundingBox(),
                player.blockInteractionRange(), delay.get(), voidOnly.get(), minimumDrop.get(), motion);
        final BlockHitResult hit = planner.find(player.getDeltaMovement(), player.onGround(), player.getGravity(),
                Math.max(0, nextClick - player.tickCount));
        if (hit == null) return null;
        final BlockPos target = hit.getBlockPos().relative(hit.getDirection());
        return new Placement(target, hit.getLocation(), hit.getDirection(), inventory.getItem(slot).getItem(), slot,
                motion.nextEye());
    }

    static int blockSlot(Inventory inventory, Mode swap, Predicate<ItemStack> usable, boolean offhand) {
        // Try both hands in vanilla order before making an automatic hotbar selection.
        final int held = HotbarManager.find(inventory, Mode.NONE, usable, offhand);
        if (held >= 0 || swap == Mode.NONE) return held;
        return HotbarManager.find(inventory, swap, usable, false);
    }

    private Motion motion(LocalPlayer player) {
        // Rotation requests precede KeyboardInput.tick. Last tick's keys can still be pointing into a turn.
        final Options keys = Minecraft.getInstance().options;
        final int left = Boolean.compare(keys.keyLeft.isDown(), keys.keyRight.isDown());
        final int forward = Boolean.compare(keys.keyUp.isDown(), keys.keyDown.isDown());
        final double speed = player.isMovingSlowly() ? player.getAttributeValue(Attributes.SNEAKING_SPEED) : 1;
        final Vec3 raw = new Vec3(left, 0, forward).scale(0.98F * speed);
        final Vec3 keysDown = raw.lengthSqr() > 1 ? raw.normalize() : raw;

        // The current silent yaw can be halfway through a turn. Project sustained input in the camera direction.
        final float camera = player.getYRot();
        final Vec3 input = keysDown.yRot(-camera * Mth.DEG_TO_RAD);
        final Vec3 ground = input.scale(player.getSpeed());
        final Vec3 air = input.scale(player.isSprinting() ? 0.026 : 0.02);
        final Vec3 eye = player.getEyePosition();
        final float yaw = movementFix.get() ? camera : RotationManager.getInstance().movementYaw(player, camera);
        final Vec3 step = player.onGround() ? ground : air;
        final Vec3 nextEye = eye.add(player.getDeltaMovement()).add(step.yRot((camera - yaw) * Mth.DEG_TO_RAD));
        return new Motion(takeoffY, ground, air, nextEye);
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
