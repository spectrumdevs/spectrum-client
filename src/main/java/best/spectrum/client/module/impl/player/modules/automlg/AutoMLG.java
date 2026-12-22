/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.automlg;

import best.spectrum.client.event.EventPhase;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.SendMovementPacketsEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.TeleportEvent;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import best.spectrum.client.util.rotation.Rotation;
import best.spectrum.client.util.rotation.RotationManager;
import best.spectrum.client.util.rotation.RotationMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jspecify.annotations.Nullable;

import java.util.EnumSet;

public final class AutoMLG extends Module {
    enum Type {
        WATER, POWDER_SNOW, LADDER
    }

    private enum Aim {
        SILENT, NONE
    }

    private final EnumMultiSelectSetting<Type> types = EnumMultiSelectSetting.builder("types", Type.class)
            .description("Try water first, then powder snow, then ladders with an existing or hotbar backing block")
            .defaultValue(EnumSet.allOf(Type.class))
            .build();
    private final IntSetting minimumFallHeight = IntSetting.builder("minimum-fall-height")
            .description("Only catch damaging falls predicted to reach this many blocks")
            .defaultValue(4).bounds(4, 50).step(1).unit(" blocks")
            .build();
    private final DoubleSetting range = DoubleSetting.builder("range")
            .description("Maximum distance from your eyes to the placement point")
            .defaultValue(4.6D).bounds(1D, 6D).step(0.1D).precision(1).unit(" blocks")
            .build();
    private final BooleanSetting pickup = BooleanSetting.builder("pickup")
            .description("Collect the water or powder snow after landing")
            .defaultValue(true)
            .build();
    private final EnumSetting<Aim> rotation = EnumSetting.builder("rotation", Aim.class)
            .description("Aim silently or only use blocks under your crosshair")
            .defaultValue(Aim.SILENT)
            .build();
    private final EnumSetting<Mode> swap = EnumSetting.builder("swap", Mode.class)
            .description("Show the selected item or switch only during each use")
            .defaultValue(Mode.SILENT)
            .build();
    private final BooleanSetting swapBack = BooleanSetting.builder("swap-back")
            .description("Restore the original slot when the catch ends")
            .visibleWhen(() -> swap.get() == Mode.NORMAL)
            .defaultValue(true)
            .build();

    private @Nullable Clutch plan;
    private @Nullable Clutch support;
    private @Nullable Clutch placed;
    private int placedAt;

    public AutoMLG() {
        super("AutoMLG", "Catch damaging falls with water, powder snow or a ladder");
        addSettings(types, minimumFallHeight, range, pickup, rotation, swap, swapBack);
    }

    public static boolean isCatching() {
        return ModuleManager.getInstance().active(AutoMLG.class).filter(mlg -> mlg.plan != null).isPresent();
    }

    public boolean keepSupportSlot(Minecraft minecraft) {
        // The ladder click will sync its own slot. Hand swaps and drops need the original slot first.
        return support != null && swap.get() == Mode.SILENT && canUse(minecraft, minecraft.player)
                && support.supportFace(minecraft.level) != null
                && ((KeyMappingAccessor) minecraft.options.keySwapOffhand).spectrum$pendingClicks() == 0
                && ((KeyMappingAccessor) minecraft.options.keyDrop).spectrum$pendingClicks() == 0;
    }

    public static Input movementInput(ClientInput source, Input original) {
        final RotationManager rotations = RotationManager.getInstance();
        final AutoMLG mlg = ModuleManager.getInstance().active(AutoMLG.class).orElse(null);
        final LocalPlayer player = Minecraft.getInstance().player;
        if (mlg == null || mlg.plan == null || player == null || player.input != source || player.onGround()
                || !mlg.hasAim(rotations)) return original;

        player.setSprinting(false);
        return mlg.plan.steer(player, rotations.movementYaw(player, player.getYRot()));
    }

    @Subscribe(phase = EventPhase.EARLY)
    private void onRotation(RotationRequestEvent event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (!canUse(minecraft, event.player())) {
            reset();
            return;
        }

        plan = nextAction(event.player());
        support = null;
        if (plan == null) {
            HotbarManager.getInstance().release(this);
        } else if (rotation.get() == Aim.SILENT) {
            event.request(this, plan.rotation(event.player()), RotationMode.SILENT, 1, true, false);
        }
    }

    private @Nullable Clutch nextAction(LocalPlayer player) {
        if (placed != null && player.tickCount - placedAt <= 20 && placed.present(player)) {
            // Hold the approach until contact. Taking the source back early can restore fall damage.
            if (!player.onGround() && !player.onClimbable() && player.getY() >= placed.landing().getY()) return placed;
            if (pickup.get() && placed.isBucket() && player.onGround()
                    && player.getInventory().getItem(placed.slot()).is(Items.BUCKET)) return placed.pickup();
        }
        placed = null;
        if (player.onGround() || player.getDeltaMovement().y >= 0 || player.isInWater() || player.isInLava()
                || player.isInPowderSnow || player.onClimbable() || player.hasEffect(MobEffects.SLOW_FALLING)
                || player.hasEffect(MobEffects.LEVITATION)) return null;

        // A fresh momentum projection can move to a different cell between the two clicks.
        if (support != null && types.get().contains(Type.LADDER)) {
            final Clutch ladder = support.ladderAfterSupport(player, range.get(), rotation.get() == Aim.NONE);
            if (ladder != null && ladder.clearApproach(player)) return ladder;
        }
        return Clutch.find(player, types.get(), minimumFallHeight.get(), range.get(), rotation.get() == Aim.NONE);
    }

    @Subscribe
    private void onSendMovement(SendMovementPacketsEvent.Pre event) {
        final RotationManager rotations = RotationManager.getInstance();
        final LocalPlayer player = event.player();
        if (!rotations.owns(this) || !canUse(Minecraft.getInstance(), player)) return;

        // The next click uses this packet's eye position and may target a support we just placed.
        final Clutch next = nextAction(player);
        if (next != null && next != placed) {
            final boolean hasMovementInput = player.xxa != 0 || player.zza != 0;
            rotations.retargetAfterMovement(this, next.rotation(player), hasMovementInput);
        }
    }

    private static boolean canUse(Minecraft minecraft, LocalPlayer player) {
        return RotationManager.canRotate(minecraft) && minecraft.getCameraEntity() == player
                && minecraft.gui.screen() == null && minecraft.isWindowActive() && minecraft.mouseHandler.isMouseGrabbed()
                && !player.getAbilities().mayfly && !player.getAbilities().flying && !player.isFallFlying()
                && !player.isPassenger() && !player.isUsingItem() && !player.isHandsBusy()
                && !minecraft.gameMode.isDestroying();
    }

    private boolean hasAim(RotationManager rotations) {
        return rotation.get() == Aim.SILENT ? rotations.owns(this) : rotations.owner() == null;
    }

    @Subscribe
    private void onInput(PostHotbarInputEvent event) {
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer player = minecraft.player;
        final RotationManager rotations = RotationManager.getInstance();
        if (plan == null || plan == placed || !hasAim(rotations) || !canUse(minecraft, player)) return;

        // UseItemOn carries no angles. Only the last sent direction is available to the server.
        final boolean silent = rotation.get() == Aim.SILENT;
        final Rotation aim = silent ? rotations.lastSent() : null;
        if (silent && aim == null) return;
        if (!tryUse(minecraft, plan, aim)) return;

        if (plan.supportFace(minecraft.level) != null) {
            support = plan;
        } else if (plan.item() == Items.BUCKET) {
            placed = null;
        } else if (plan.present(player)) {
            placed = plan;
            placedAt = player.tickCount;
        }
    }

    private boolean tryUse(Minecraft minecraft, Clutch action, @Nullable Rotation aim) {
        final LocalPlayer player = minecraft.player;
        final double reach = action.item() == Items.BUCKET ? player.blockInteractionRange() : range.get();
        if (!action.inReach(player.getEyePosition(), reach) || !action.clearApproach(player)) return false;

        final Inventory inventory = player.getInventory();
        final ItemStack stack = inventory.getItem(action.slot());
        if (!stack.is(action.item()) || player.getCooldowns().isOnCooldown(stack)
                || !stack.isItemEnabled(minecraft.level.enabledFeatures())) return false;

        final InteractionHand hand = action.slot() == Inventory.SLOT_OFFHAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        // Let vanilla restore the server slot on its next carried-item sync.
        return HotbarManager.getInstance().use(this, inventory, action.slot(), swap.get(), swapBack.get(), () -> true,
                () -> use(minecraft, action, hand, stack, aim));
    }

    private boolean use(Minecraft minecraft, Clutch action, InteractionHand hand, ItemStack stack, @Nullable Rotation aim) {
        final LocalPlayer player = minecraft.player;
        final float yaw = player.getYRot();
        final float pitch = player.getXRot();
        try {
            // Vanilla buckets raycast again inside use(), using the player's actual angles.
            if (aim != null) {
                player.setYRot(aim.yaw());
                player.setXRot(aim.pitch());
            }
            return interact(minecraft, action, hand, stack);
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    private boolean interact(Minecraft minecraft, Clutch action, InteractionHand hand, ItemStack stack) {
        final LocalPlayer player = minecraft.player;
        final HitResult ray = stack.getItem() instanceof BlockItem
                ? LocalPlayer.pick(player, range.get(), player.entityInteractionRange(), 1F)
                : player.raycastHitResult(1F, player);
        if (!(ray instanceof BlockHitResult hit) || hit.isWorldBorderHit()) return false;

        // An empty bucket picks up the source, but the normal crosshair can hit the block behind it.
        final boolean collecting = stack.is(Items.BUCKET);
        final BlockHitResult target = collecting
                ? Item.getPlayerPOVHitResult(minecraft.level, player, ClipContext.Fluid.SOURCE_ONLY) : hit;
        // The server checks the clicked block's bounding box with a one-block allowance.
        if (!action.matches(target) || !player.isWithinBlockInteractionRange(target.getBlockPos(), 1)
                || !minecraft.level.getWorldBorder().isWithinBounds(target.getBlockPos())) return false;
        if (!collecting && !player.getEyePosition().closerThan(hit.getLocation(), range.get())) return false;

        if (stack.getItem() instanceof BlockItem block) {
            final BlockPlaceContext context = new BlockPlaceContext(player, hand, stack, hit);
            if (!context.canPlace() || !context.getClickedPos().equals(action.target())) return false;
            final BlockState state = block.getBlock().getStateForPlacement(context);
            if (state == null || action.item() == Items.LADDER && state.getValue(LadderBlock.FACING) != action.face()
                    || !state.canSurvive(minecraft.level, action.target())
                    || !minecraft.level.isUnobstructed(state, action.target(), CollisionContext.placementContext(player)))
                return false;
        }

        final SwingAnimation swing = stack.getInteractAnimation();
        InteractionResult result = InteractionResult.PASS;
        if (hit.getType() == HitResult.Type.BLOCK) {
            result = minecraft.gameMode.useItemOn(player, hand, hit);
        }
        if (result instanceof InteractionResult.Pass && !stack.isEmpty()) {
            result = minecraft.gameMode.useItem(player, hand);
        }
        if (!(result instanceof InteractionResult.Success success)) return false;
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(hand, swing, false);
        }
        if (swap.get() == Mode.NORMAL) {
            player.itemUsed(hand);
        }
        return true;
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
        plan = null;
        support = null;
        placed = null;
        RotationManager.getInstance().release(this);
        HotbarManager.getInstance().release(this);
    }
}
