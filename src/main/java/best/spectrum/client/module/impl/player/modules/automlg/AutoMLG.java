/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules.automlg;

import best.spectrum.client.event.PlacementRequestEvent;
import best.spectrum.client.event.PlacementRequestEvent.Turn;
import best.spectrum.client.event.PostHotbarInputEvent;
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
import best.spectrum.client.util.placement.Placement;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.placement.PlacementManager.Aim;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.EnumSet;

public final class AutoMLG extends Module {
    enum Type {
        WATER, POWDER_SNOW, LADDER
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
    private final EnumSetting<Mode> swap = HotbarManager.swapSetting(Mode.SILENT, this::reset);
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
                || !PlacementManager.getInstance().controls(mlg)) return original;

        player.setSprinting(false);
        return mlg.plan.steer(player, rotations.movementYaw(player, player.getYRot()));
    }

    @Subscribe
    private void onPlacement(PlacementRequestEvent event) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (!canUse(minecraft, event.player())) {
            reset();
            return;
        }

        plan = nextAction(event.player());
        support = null;
        if (plan != null) {
            event.request(new PlacementRequestEvent.Request(this, plan.placement(), range.get(), swap.get(),
                    swapBack.get(), Turn.instant(rotation.get(), 2), this::followUp));
        }
    }

    private @Nullable Clutch nextAction(LocalPlayer player) {
        if (placed != null && player.tickCount - placedAt <= 20 && placed.present(player)) {
            // Hold the approach until contact. Taking the source back early can restore fall damage.
            if (!player.onGround() && !player.onClimbable() && player.getY() >= placed.landing().getY()) return placed;
            if (pickup.get() && placed.isBucket() && player.onGround()
                    && swap.get().allows(player.getInventory(), placed.slot())
                    && player.getInventory().getItem(placed.slot()).is(Items.BUCKET)) return placed.pickup();
        }
        placed = null;
        if (player.onGround() || player.getDeltaMovement().y >= 0 || player.isInWater() || player.isInLava()
                || player.isInPowderSnow || player.onClimbable() || player.hasEffect(MobEffects.SLOW_FALLING)
                || player.hasEffect(MobEffects.LEVITATION)) return null;

        // A fresh momentum projection can move to a different cell between the two clicks.
        if (support != null && types.get().contains(Type.LADDER)) {
            final Clutch ladder = support.ladderAfterSupport(player, range.get(), rotation.get() == Aim.NONE, swap.get());
            if (ladder != null && ladder.clearApproach(player)) return ladder;
        }
        return Clutch.find(player, types.get(), minimumFallHeight.get(), range.get(), rotation.get() == Aim.NONE, swap.get());
    }

    private @Nullable Placement followUp(LocalPlayer player) {
        final Clutch next = nextAction(player);
        return next == null || next == placed ? null : next.placement();
    }

    private static boolean canUse(Minecraft minecraft, LocalPlayer player) {
        return PlacementManager.canUse(minecraft, player) && !player.getAbilities().mayfly;
    }

    @Subscribe
    private void onInput(PostHotbarInputEvent event) {
        final Minecraft minecraft = event.minecraft();
        final LocalPlayer player = minecraft.player;
        if (plan == null || plan == placed || !canUse(minecraft, player)) return;

        final double reach = plan.item() == Items.BUCKET ? player.blockInteractionRange() : range.get();
        if (!plan.inReach(player.getEyePosition(), reach) || !plan.clearApproach(player)) return;
        if (PlacementManager.getInstance().place(this, minecraft) != PlacementManager.Result.SUCCESS) return;

        if (plan.supportFace(minecraft.level) != null) {
            support = plan;
        } else if (plan.item() == Items.BUCKET) {
            placed = null;
        } else if (plan.present(player)) {
            placed = plan;
            placedAt = player.tickCount;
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
        plan = null;
        support = null;
        placed = null;
        PlacementManager.getInstance().release(this);
    }
}
