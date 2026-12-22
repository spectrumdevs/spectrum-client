/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.module.setting.NumericRange;
import best.spectrum.client.util.rotation.Rotation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

final class AuraAttack {
    private boolean useHeld;
    private boolean using;
    private long nextAttack;
    private int lastAttackedId = Integer.MIN_VALUE;

    int lastAttackedId() {
        return lastAttackedId;
    }

    void reset() {
        useHeld = false;
        using = false;
        nextAttack = 0;
        lastAttackedId = Integer.MIN_VALUE;
    }

    void beginTick(Minecraft minecraft) {
        final LocalPlayer player = minecraft.player;
        final KeyMapping use = minecraft.options.keyUse;
        beginTick(use.isDown(), pending(use), player.isUsingItem(), player.isHandsBusy());
    }

    void beginTick(boolean held, boolean pending, boolean active, boolean busy) {
        // Vanilla can release the item later in this input phase. Keep this sample through rendering.
        using = useHeld || held || pending || active || busy;
        useHeld = held;
    }

    private static boolean pending(KeyMapping key) {
        return ((KeyMappingAccessor) key).spectrum$pendingClicks() > 0;
    }

    boolean usingItem(Minecraft minecraft) {
        final KeyMapping use = minecraft.options.keyUse;
        return using || use.isDown() || pending(use) || minecraft.player.isUsingItem() || minecraft.player.isHandsBusy();
    }

    static boolean allowsWeapon(ItemStack stack, AuraSettings settings) {
        if (stack.is(ItemTags.SPEARS) || stack.has(DataComponents.PIERCING_WEAPON)) return false;
        if (!settings.requireWeapon.get()) return true;

        final Set<AuraSettings.Weapon> weapons = settings.weapons.get();
        return weapons.contains(AuraSettings.Weapon.SWORD) && stack.is(ItemTags.SWORDS)
                || weapons.contains(AuraSettings.Weapon.AXE) && stack.is(ItemTags.AXES)
                || weapons.contains(AuraSettings.Weapon.MACE) && stack.is(Items.MACE)
                || weapons.contains(AuraSettings.Weapon.TRIDENT) && stack.is(Items.TRIDENT);
    }

    @Nullable EntityHitResult validate(Minecraft minecraft, AuraSettings settings, Entity target, @Nullable Rotation sent) {
        final LocalPlayer player = minecraft.player;
        if (sent == null || minecraft.gameMode.isSpectator() || minecraft.gameMode.isDestroying()
                || pending(minecraft.options.keyAttack) || usingItem(minecraft)
                || settings.disableInContainers.get() && player.containerMenu.containerId > InventoryMenu.CONTAINER_ID)
            return null;

        final ItemStack stack = player.getMainHandItem();
        if (!stack.isItemEnabled(minecraft.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)
                || player.getCooldowns().isOnCooldown(stack)
                || !ready(settings.hitDelay.get(), player.getAttackStrengthScale(0F), System.nanoTime()))
            return null;

        final double range = settings.attackRange.get();
        final Vec3 eye = player.getEyePosition();
        final Vec3 direction = Vec3.directionFromRotation(sent.pitch(), sent.yaw());
        // Clip just past the endpoint so a hit exactly at the range limit is included.
        final EntityHitResult hit = AuraTargeting.hit(player, target, eye, eye.add(direction.scale(range + 1.0E-5)));
        if (hit == null || eye.distanceToSqr(hit.getLocation()) > range * range
                || !player.getAttackRangeWith(stack).isInRange(player, hit.getLocation())) return null;
        return hit;
    }

    private boolean ready(boolean hitDelay, float strength, long now) {
        return !using && (hitDelay ? strength >= 1F : nextAttack == 0 || now - nextAttack >= 0);
    }

    void accepted(int id, AuraSettings settings, long now) {
        if (settings.mode.get() == AuraSettings.Mode.SWITCH) {
            lastAttackedId = id;
        }
        if (settings.hitDelay.get()) {
            nextAttack = 0;
            return;
        }

        final NumericRange cps = settings.cps.get();
        final double rate = cps.min() + ThreadLocalRandom.current().nextDouble() * (cps.max() - cps.min());
        nextAttack = now + Math.round(1_000_000_000D / rate);
    }
}
