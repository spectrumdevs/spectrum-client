/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumSet;

public final class NoSlow extends Module {
    private enum Mode {
        VANILLA, GRIM
    }

    private enum Action {
        SWORD_BLOCK, SHIELD, OTHER_BLOCK, BOW, CROSSBOW, TRIDENT, SPEAR, EATING, DRINKING,
        SPYGLASS, GOAT_HORN, BRUSH, BUNDLE, NO_ANIMATION
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("NoSlow mode")
            .defaultValue(Mode.VANILLA)
            .build();
    private final EnumMultiSelectSetting<Action> actions = EnumMultiSelectSetting.builder("actions", Action.class)
            .description("Remove item slowdown during these actions")
            .defaultValue(EnumSet.allOf(Action.class))
            .build();
    private final BooleanSetting sprint = BooleanSetting.builder("sprint")
            .description("Allow sprinting during selected actions. Disable to walk instead.")
            .defaultValue(true)
            .build();
    private int grimJumpTick;

    public NoSlow() {
        super("NoSlow", "Remove movement slowdown while using items");
        addSettings(mode, actions, sprint);
    }

    public boolean appliesTo(ItemStack stack) {
        return actions.get().contains(actionFor(stack));
    }

    public boolean removesSlowdown(int tick, boolean jumping) {
        return switch (mode.get()) {
            case VANILLA -> true;
            case GRIM -> {
                // Anchor alternation to takeoff so the following tick always takes slowdown.
                if (jumping) {
                    grimJumpTick = tick;
                }
                yield ((tick - grimJumpTick) & 1) == 0;
            }
        };
    }

    public boolean allowsSprinting() {
        return sprint.get();
    }

    private static Action actionFor(ItemStack stack) {
        return switch (stack.getUseAnimation()) {
            case BLOCK -> {
                // Servers can give swords the block animation through a consumable component.
                if (stack.is(ItemTags.SWORDS)) {
                    yield Action.SWORD_BLOCK;
                }
                yield stack.is(Items.SHIELD) ? Action.SHIELD : Action.OTHER_BLOCK;
            }
            case BOW -> Action.BOW;
            case CROSSBOW -> Action.CROSSBOW;
            case TRIDENT -> Action.TRIDENT;
            case SPEAR -> Action.SPEAR;
            case EAT -> Action.EATING;
            case DRINK -> Action.DRINKING;
            case SPYGLASS -> Action.SPYGLASS;
            case TOOT_HORN -> Action.GOAT_HORN;
            case BRUSH -> Action.BRUSH;
            case BUNDLE -> Action.BUNDLE;
            case NONE -> Action.NO_ANIMATION;
        };
    }
}
