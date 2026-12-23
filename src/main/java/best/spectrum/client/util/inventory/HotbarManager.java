/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.inventory;

import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class HotbarManager {
    public enum Mode {
        NORMAL, SILENT, NONE;

        public boolean allows(Inventory inventory, int slot) {
            return slot == Inventory.SLOT_OFFHAND
                    || Inventory.isHotbarSlot(slot) && (this != NONE || slot == inventory.getSelectedSlot());
        }
    }

    private static final HotbarManager INSTANCE = new HotbarManager();

    private record Selection(Module owner, Inventory inventory, int original, int selected) {
    }

    private @Nullable Selection held;
    private boolean busy;

    HotbarManager() {
    }

    public static HotbarManager getInstance() {
        return INSTANCE;
    }

    public static EnumSetting<Mode> swapSetting(Mode defaultMode, Runnable onChange) {
        return EnumSetting.builder("swap", Mode.class)
                .description("Normal visibly switches slots. Silent keeps your current item visible. None leaves switching to you.")
                .defaultValue(defaultMode)
                .onChange(onChange)
                .build();
    }

    /** Prefer the selected slot, then other selectable slots, then the offhand if allowed. */
    public static int find(Inventory inventory, Mode mode, Predicate<ItemStack> matches, boolean offhand) {
        final int count = mode == Mode.NONE ? 1 : Inventory.SELECTION_SIZE;
        for (int i = 0; i < count; i++) {
            final int slot = (inventory.getSelectedSlot() + i) % Inventory.SELECTION_SIZE;
            final ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && matches.test(stack)) return slot;
        }
        if (offhand) {
            final ItemStack stack = inventory.getItem(Inventory.SLOT_OFFHAND);
            if (!stack.isEmpty() && matches.test(stack)) return Inventory.SLOT_OFFHAND;
        }
        return Inventory.NOT_FOUND_INDEX;
    }

    /** Normal switches last until release. Silent switches are confined to the synchronous action. */
    public boolean use(Module module, Inventory inventory, int slot, Mode mode, boolean swapBack, BooleanSupplier action) {
        return use(module, inventory, slot, mode, swapBack, () -> false, action);
    }

    /** A multi-tick action can defer the server's swap back until the next vanilla slot sync. */
    public boolean use(Module module, Inventory inventory, int slot, Mode mode, boolean swapBack,
                       BooleanSupplier keepServerSlot, BooleanSupplier action) {
        // Recheck after vanilla processes scroll and number keys between planning and use.
        if (busy || !mode.allows(inventory, slot)) return false;
        final int before = inventory.getSelectedSlot();
        if (held != null && (held.inventory() != inventory || held.selected() != before)) {
            held = null;
        }
        if (held != null && held.owner() != module) return false;

        final boolean select = mode != Mode.NONE && slot != Inventory.SLOT_OFFHAND;
        busy = true;
        boolean success = false;
        boolean deferSync = false;
        try {
            if (select) {
                inventory.setSelectedSlot(slot);
            }
            success = action.getAsBoolean();
            deferSync = success && mode == Mode.SILENT && keepServerSlot.getAsBoolean();
            return success;
        } finally {
            busy = false;
            if (select && inventory.getSelectedSlot() == slot) {
                if (deferSync) {
                    inventory.setSelectedSlot(before);
                } else if (!success || mode == Mode.SILENT) {
                    restore(inventory, before);
                } else if (swapBack) {
                    held = new Selection(module, inventory, held == null ? before : held.original(), slot);
                } else {
                    held = null;
                }
            }
        }
    }

    public void release(Module module) {
        if (held == null || held.owner() != module) return;
        final Selection previous = held;
        held = null;
        // A manual selection wins. Hand swaps and drops need the restored slot before handleKeybinds.
        if (previous.inventory().getSelectedSlot() == previous.selected()) {
            restore(previous.inventory(), previous.original());
        }
    }

    private static void restore(Inventory inventory, int slot) {
        if (inventory.getSelectedSlot() == slot) return;
        inventory.setSelectedSlot(slot);
        if (!(inventory.player instanceof LocalPlayer player)) return;
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == player && minecraft.gameMode != null) {
            ((MultiPlayerGameModeInvoker) minecraft.gameMode).spectrum$ensureHasSentCarriedItem();
        }
    }
}
