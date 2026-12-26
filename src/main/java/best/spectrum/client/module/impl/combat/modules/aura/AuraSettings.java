/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.aura;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.DoubleSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.NumericRange;
import best.spectrum.client.module.setting.RangeSetting;
import best.spectrum.client.util.rotation.RotationMode;

import java.util.EnumSet;
import java.util.Set;

final class AuraSettings {
    enum Mode { SINGLE, SWITCH }
    enum Priority { DISTANCE, DISTANCE_REVERSE, HEALTH, HEALTH_REVERSE, HURTTIME, FOV }
    enum Weapon { SWORD, AXE, MACE, TRIDENT }
    enum Target { PLAYERS, HOSTILES, PASSIVE, NEUTRAL, FIREBALLS }
    enum Teams { NONE, SCOREBOARD, HYPIXEL }
    enum AimPoint { NEAREST, HEAD, TORSO, FEET }
    enum AutoBlock { NONE, FAKE }

    final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("Choose the best target each tick or switch after each hit")
            .defaultValue(Mode.SINGLE).build();
    final EnumSetting<Priority> priority = EnumSetting.builder("priority", Priority.class)
            .description("Hurttime falls back to distance with 1.9 Hit Delay")
            .defaultValue(Priority.DISTANCE).visibleWhen(() -> mode.get() == Mode.SINGLE).build();
    final DoubleSetting attackRange = DoubleSetting.builder("attack-range")
            .description("Maximum clear hit distance, limited by weapon reach")
            .defaultValue(3D).bounds(0D, 6D).onChange(this::constrainRanges).build();
    final BooleanSetting walls = BooleanSetting.builder("walls")
            .description("Allow attacks through blocks").defaultValue(false).build();
    final DoubleSetting wallRange = DoubleSetting.builder("wall-range")
            .description("Maximum hit distance through blocks, limited by weapon reach")
            .defaultValue(3D).bounds(0D, 6D).visibleWhen(walls::get).build();
    final DoubleSetting aimRange = DoubleSetting.builder("aim-range")
            .description("Start aiming at this distance or closer")
            .defaultValue(4D).bounds(0D, 6D).onChange(this::constrainRanges).build();
    final DoubleSetting fov = DoubleSetting.builder("FOV")
            .description("Full angle around the crosshair in which to look for targets")
            .defaultValue(360D).bounds(0D, 360D).unit("°").build();

    final BooleanSetting hitDelay = BooleanSetting.builder("hit-delay").displayName("1.9 Hit Delay")
            .description("Wait for a fully charged attack").defaultValue(true).build();
    final RangeSetting cps = RangeSetting.builder("CPS")
            .description("Attacks per second").defaultValue(new NumericRange(8, 12))
            .bounds(1, 20).step(1).precision(0).visibleWhen(() -> !hitDelay.get()).build();
    final BooleanSetting requireWeapon = BooleanSetting.builder("require-weapon")
            .description("Only target while holding a selected weapon").build();
    final EnumMultiSelectSetting<Weapon> weapons = EnumMultiSelectSetting.builder("weapons", Weapon.class)
            .defaultValue(EnumSet.allOf(Weapon.class)).visibleWhen(requireWeapon::get).build();
    final BooleanSetting preventBlockInteractions = BooleanSetting.builder("prevent-block-interactions")
            .description("Stop mining, placing and activating blocks while aiming")
            .defaultValue(true).build();
    final BooleanSetting disableOnWorldChange = BooleanSetting.builder("disable-on-world-change")
            .defaultValue(true).build();
    final BooleanSetting disableInContainers = BooleanSetting.builder("disable-in-containers")
            .description("Pause Aura in inventory and container screens").defaultValue(true).build();

    final EnumMultiSelectSetting<Target> targets = EnumMultiSelectSetting.builder("targets", Target.class)
            .defaultValue(Set.of(Target.PLAYERS, Target.HOSTILES)).build();
    final EnumSetting<Teams> teams = EnumSetting.builder("teams", Teams.class)
            .description("Ignore teammates").defaultValue(Teams.SCOREBOARD).build();
    final BooleanSetting targetInvisible = BooleanSetting.builder("target-invisible").build();
    final BooleanSetting skipShields = BooleanSetting.builder("skip-shields")
            .description("Ignore players actively using a shield").build();

    final EnumSetting<RotationMode> rotationMode = EnumSetting.builder("rotation-mode", RotationMode.class)
            .defaultValue(RotationMode.SILENT).build();
    final EnumSetting<AimPoint> aimPoint = EnumSetting.builder("aim-point", AimPoint.class)
            .defaultValue(AimPoint.NEAREST).build();
    final BooleanSetting movementFix = BooleanSetting.builder("movement-fix")
            .description("Keep movement relative to the visible camera")
            .defaultValue(true).visibleWhen(() -> rotationMode.get() == RotationMode.SILENT).build();
    final BooleanSetting lockMouse = BooleanSetting.builder("lock-mouse")
            .description("Ignore mouse look while aiming")
            .defaultValue(true).visibleWhen(() -> rotationMode.get() == RotationMode.CAMERA).build();

    final EnumSetting<AutoBlock> autoBlock = EnumSetting.builder("autoBlock-mode", AutoBlock.class)
            .displayName("Mode").description("Fake requests a cosmetic sword pose from Animations")
            .defaultValue(AutoBlock.NONE).build();
    final DoubleSetting autoBlockRange = DoubleSetting.builder("autoBlock-range")
            .defaultValue(4D).bounds(0D, 6D).visibleWhen(() -> autoBlock.get() != AutoBlock.NONE).build();

    double wallReach() {
        return walls.get() ? wallRange.get() : 0D;
    }

    private void constrainRanges() {
        if (aimRange.get() < attackRange.get()) {
            aimRange.set(attackRange.get());
        }
    }
}
