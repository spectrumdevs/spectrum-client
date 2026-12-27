/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.event.AttackEvent;
import best.spectrum.client.event.BlockInteractionEvent;
import best.spectrum.client.event.PostHotbarInputEvent;
import best.spectrum.client.event.RotationRequestEvent;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.util.placement.PlacementManager;
import best.spectrum.client.util.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.EntityHitResult;
import org.jspecify.annotations.Nullable;

public final class Aura extends Module {
    private final AuraSettings settings = new AuraSettings();
    private final AuraAttack attack = new AuraAttack();
    private long generation;
    private @Nullable Entity target;
    private boolean hasBlockTarget;
    private @Nullable Entity attempting;

    public Aura() {
        super("Aura", "Automatically aim at and attack nearby targets");

        addSettings(settings.mode, settings.priority, settings.attackRange, settings.walls, settings.wallRange,
                settings.aimRange, settings.fov);
        addGroup(SettingGroup.builder("attacks")
                .add(settings.hitDelay).add(settings.cps)
                .add(settings.requireWeapon).add(settings.weapons)
                .add(settings.preventBlockInteractions).add(settings.disableOnWorldChange)
                .add(settings.disableInContainers).build());
        addGroup(SettingGroup.builder("targets")
                .add(settings.targets).add(settings.teams)
                .add(settings.targetInvisible).add(settings.skipShields).build());
        addGroup(SettingGroup.builder("rotations")
                .add(settings.rotationMode).add(settings.aimPoint)
                .add(settings.movementFix).add(settings.lockMouse).build());
        addGroup(SettingGroup.builder("autoBlock")
                .add(settings.autoBlock).add(settings.autoBlockRange).build());
    }

    @Subscribe
    private void onRotation(RotationRequestEvent event) {
        final RotationManager rotations = RotationManager.getInstance();
        if (generation != rotations.generation()) {
            attack.reset();
            generation = rotations.generation();
        }
        target = null;
        hasBlockTarget = false;
        final Minecraft minecraft = Minecraft.getInstance();
        if (PlacementManager.getInstance().takesPriorityOver(0) || !canTarget(minecraft)) return;

        attack.beginTick(minecraft);
        final AuraTargeting.Selection selection = AuraTargeting.select(event.player(), settings, attack.lastAttackedId(),
                rotations.lastSent());
        hasBlockTarget = selection.hasBlockTarget();
        target = selection.target();
        if (target != null) {
            event.request(this, selection.rotation(), settings.rotationMode.get(), 0,
                    settings.movementFix.get(), settings.lockMouse.get());
        }
    }

    private boolean canTarget(Minecraft minecraft) {
        return RotationManager.canRotate(minecraft) && minecraft.getCameraEntity() == minecraft.player
                && !pausedInContainer(minecraft)
                && AuraAttack.allowsWeapon(minecraft.player.getMainHandItem(), settings);
    }

    private boolean pausedInContainer(Minecraft minecraft) {
        return settings.disableInContainers.get() && (minecraft.gui.screen() instanceof AbstractContainerScreen<?>
                || minecraft.player.containerMenu.containerId > InventoryMenu.CONTAINER_ID);
    }

    private boolean hasTarget(Minecraft minecraft) {
        return target != null && canTarget(minecraft)
                && AuraTargeting.eligible(minecraft.player, target, settings);
    }

    public static boolean isTargeting() {
        return RotationManager.getInstance().owner() instanceof Aura aura && aura.hasTarget(Minecraft.getInstance());
    }

    public static boolean isAttacking() {
        return RotationManager.getInstance().owner() instanceof Aura aura && aura.attempting != null;
    }

    public static boolean isFakeBlocking() {
        final Minecraft minecraft = Minecraft.getInstance();
        final RotationManager rotations = RotationManager.getInstance();
        return ModuleManager.getInstance().active(Aura.class).filter(aura -> aura.hasBlockTarget
                && aura.settings.autoBlock.get() == AuraSettings.AutoBlock.FAKE
                && aura.generation == rotations.generation()
                && (rotations.owns(aura) || rotations.resolved() == null && aura.target == null)
                && aura.canTarget(minecraft) && !aura.attack.usingItem(minecraft)).isPresent();
    }

    @Subscribe
    private void onBlockInteraction(BlockInteractionEvent event) {
        if (settings.preventBlockInteractions.get() && RotationManager.getInstance().owns(this)
                && hasTarget(event.minecraft())) {
            event.cancel();
        }
    }

    @Subscribe
    private void onPostHotbarInput(PostHotbarInputEvent event) {
        final RotationManager rotations = RotationManager.getInstance();
        if (!rotations.owns(this)) return;
        final Minecraft minecraft = event.minecraft();
        // The hotbar or screen can change between the pre-pick request and this input phase.
        if (!hasTarget(minecraft)) {
            rotations.release(this);
            return;
        }

        if (settings.preventBlockInteractions.get() && minecraft.gameMode.isDestroying()) {
            minecraft.gameMode.stopDestroyBlock();
        }
        final EntityHitResult hit = attack.validate(minecraft, settings, target, rotations.lastSent());
        if (hit == null) return;

        attempting = target;
        try {
            event.startAttack().accept(hit);
        } finally {
            attempting = null;
        }
    }

    @Subscribe
    private void onAttack(AttackEvent.Post event) {
        // startAttack's boolean reports block destruction. Only Post confirms an uncancelled hit.
        if (attempting != null && attempting == event.target()) {
            attack.accepted(attempting.getId(), settings, System.nanoTime());
        }
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        if (settings.disableOnWorldChange.get()) {
            ModuleManager.getInstance().setEnabled(this, false);
        } else {
            reset();
        }
    }

    @Override
    protected void onDisable() {
        reset();
    }

    private void reset() {
        RotationManager.getInstance().release(this);
        target = null;
        attempting = null;
        hasBlockTarget = false;
        attack.reset();
    }
}
