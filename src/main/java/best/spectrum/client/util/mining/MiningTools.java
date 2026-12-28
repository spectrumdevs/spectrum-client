/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.util.mining;

import best.spectrum.client.event.BlockInteractionEvent.Action;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.util.inventory.HotbarManager;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.raphimc.vialegacy.api.LegacyProtocolVersion;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.apache.commons.lang3.mutable.MutableObject;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class MiningTools {
    private static final Identifier EFFICIENCY = Identifier.withDefaultNamespace("enchantment.efficiency/mainhand");
    private static final int EFFICIENCY_SYNC_TICKS = 5;

    private int toolSlot = Inventory.NOT_FOUND_INDEX;
    private int visibleSlot;
    private int tickStartSlot = Inventory.NOT_FOUND_INDEX;
    private int switchTick;
    private int readyTick;

    public boolean hasTool() {
        return toolSlot != Inventory.NOT_FOUND_INDEX;
    }

    public boolean holdsSlot(Inventory inventory) {
        return hasTool() && inventory.getSelectedSlot() == visibleSlot;
    }

    public void beginTick(Minecraft minecraft) {
        tickStartSlot = ((MultiPlayerGameModeInvoker) minecraft.gameMode).spectrum$carriedIndex();
    }

    public void release() {
        toolSlot = Inventory.NOT_FOUND_INDEX;
    }

    public boolean mine(Module owner, Minecraft minecraft, BlockPos pos, Action action, Mode swap, int delay,
                        BooleanSupplier attack) {
        return mine(owner, minecraft, pos, action, swap, delay, false, false, attack);
    }

    boolean mine(Module owner, Minecraft minecraft, BlockPos pos, Action action, Mode swap, int delay,
                 boolean bareHand, boolean second, BooleanSupplier attack) {
        final LocalPlayer player = minecraft.player;
        final BlockState state = minecraft.level.getBlockState(pos);
        final Inventory inventory = player.getInventory();
        final LegacyMining legacy = LegacyMining.forPlayer(player);
        final int best = second && hasTool() && canKeepForBed(player, pos, state, toolSlot)
                ? toolSlot : miningSlot(player, pos, state, legacy);
        final int slot = bareHand ? keepEmptyHand(inventory, best, state, legacy) : best;
        final int selected = inventory.getSelectedSlot();
        if (!hasTool() && slot == selected) return attack.getAsBoolean();

        final MultiPlayerGameModeInvoker gameMode = (MultiPlayerGameModeInvoker) minecraft.gameMode;
        final int carried = gameMode.spectrum$carriedIndex();
        // Give a manual slot change, hand swap or drop the rest of this tick.
        if (carried != tickStartSlot && slot != carried) {
            release();
            return false;
        }

        // A held click counts down vanilla's cooldown without mining. Let the swap overlap it.
        visibleSlot = swap == Mode.SILENT ? selected : slot;
        final boolean ready = ready(carried, slot, player.tickCount, delay);
        final boolean coolingDown = action == Action.CONTINUE_DESTROY && gameMode.spectrum$destroyDelay() > 0;
        final BooleanSupplier mine = () -> {
            gameMode.spectrum$ensureHasSentCarriedItem();
            if (coolingDown) return attack.getAsBoolean();
            if (!ready) return false;
            if (legacy != null) {
                return legacy.mine(player.getAttribute(Attributes.MINING_EFFICIENCY), inventory.getSelectedItem(), attack);
            }
            // Some servers never sync the modifier. Fall back after one normal break cooldown.
            if (player.tickCount - switchTick < EFFICIENCY_SYNC_TICKS && needsEfficiencySync(player, state, pos)) {
                return false;
            }
            return attack.getAsBoolean();
        };
        if (slot == selected) return mine.getAsBoolean();

        // A successful slot change can lead to a multi-tick break, for which startAttack returns false.
        final MutableBoolean result = new MutableBoolean();
        final boolean success = HotbarManager.getInstance().use(owner, inventory, slot, swap, false,
                () -> true, () -> {
                    result.setValue(mine.getAsBoolean());
                    return true;
                });
        if (!success) {
            release();
        }
        return result.booleanValue();
    }

    private static int keepEmptyHand(Inventory inventory, int best, BlockState state, @Nullable LegacyMining legacy) {
        // A pickup filling the selected slot changes vanilla's destroying item and resets progress.
        final ItemStack stack = inventory.getItem(best);
        if (stack.isEmpty() || miningSpeed(stack, state, legacy) > 1
                || canHarvest(stack, state) != canHarvest(ItemStack.EMPTY, state)) return best;
        final int empty = inventory.getFreeSlot();
        return Inventory.isHotbarSlot(empty) ? empty : best;
    }

    boolean ready(int carried, int slot, int tick, int delay) {
        if (toolSlot != slot) {
            toolSlot = slot;
            switchTick = tick;
            readyTick = slot == carried ? tick : tick + delay;
        }
        return tick >= readyTick;
    }

    static boolean canStartHidden(LocalPlayer player, BlockState state, BlockPos pos) {
        // START alone breaks an instant block. Check the incoming tool's bonus even before it syncs.
        return state.getDestroyProgress(player, player.level(), pos) < 1 && !needsEfficiencySync(player, state, pos);
    }

    private static boolean needsEfficiencySync(LocalPlayer player, BlockState state, BlockPos pos) {
        final ItemStack stack = player.getMainHandItem();
        final float speed = stack.getDestroySpeed(state);
        if (speed <= 1) return false;

        final AttributeInstance attribute = player.getAttribute(Attributes.MINING_EFFICIENCY);
        final double synced = attribute.getValue();
        final double expected = toolEfficiency(attribute, stack);
        if (synced == expected) return false;

        // Compare both rates with vanilla's effects and penalties. A lower bonus only needs
        // to sync if the incoming tool cannot already break the block instantly.
        final float progress = state.getDestroyProgress(player, player.level(), pos);
        final float expectedProgress = (float) (progress * (speed + expected) / (speed + synced));
        if (synced > expected) return expectedProgress < 1;
        return progress < 1 && expectedProgress >= 1;
    }

    static double toolEfficiency(AttributeInstance attribute, ItemStack tool) {
        final MutableObject<AttributeModifier> bonus = new MutableObject<>();
        tool.forEachModifier(EquipmentSlot.MAINHAND, (type, modifier) -> {
            if (type.equals(Attributes.MINING_EFFICIENCY) && modifier.id().equals(EFFICIENCY)) {
                bonus.setValue(modifier);
            }
        });
        if (Objects.equals(attribute.getModifier(EFFICIENCY), bonus.get())) return attribute.getValue();

        final AttributeInstance projected = new AttributeInstance(Attributes.MINING_EFFICIENCY, ignored -> {});
        projected.replaceFrom(attribute);
        projected.removeModifier(EFFICIENCY);
        if (bonus.get() != null) {
            projected.addTransientModifier(bonus.get());
        }
        return projected.getValue();
    }

    /** Estimate a held click, including the start and cooldown of a non-instant break. */
    public static double breakTicks(LocalPlayer player, BlockPos pos) {
        final BlockState state = player.level().getBlockState(pos);
        final float hardness = state.getDestroySpeed(player.level(), pos);
        if (hardness < 0) return Double.POSITIVE_INFINITY;
        if (hardness == 0 || player.getAbilities().instabuild) return 1;

        final Inventory inventory = player.getInventory();
        final LegacyMining legacy = LegacyMining.forPlayer(player);
        final ItemStack tool = inventory.getItem(miningSlot(player, pos, state, legacy));
        final ItemStack held = inventory.getSelectedItem();
        final float base = held.getDestroySpeed(state);
        final boolean early = legacy != null && legacy.allHarvestable();
        if (early && state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) {
            return 6 + Math.ceil(hardness * 100);
        }

        // Divide out the visible hand to retain vanilla's effects, fatigue, water and airborne penalties.
        final double heldSpeed = base > 1 || early && player.hasCorrectToolForDrops(state)
                ? base + player.getAttributeValue(Attributes.MINING_EFFICIENCY) : base;
        final double factor = player.getDestroySpeed(state) / heldSpeed;
        final double speed = miningSpeed(tool, state, legacy) * factor;
        if (!(speed > 0)) return Double.POSITIVE_INFINITY;
        final int divisor = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) ? 30 : 100;
        final double ticks = hardness * divisor / speed;
        return ticks <= 1 ? 1 : 6 + Math.ceil(ticks);
    }

    public static boolean sameTool(LocalPlayer player, BlockPos first, BlockPos second) {
        final BlockState firstState = player.level().getBlockState(first);
        final BlockState secondState = player.level().getBlockState(second);
        if (firstState == secondState) return true;
        final LegacyMining legacy = LegacyMining.forPlayer(player);
        final int slot = miningSlot(player, first, firstState, legacy);
        if (canKeepForBed(player, second, secondState, slot)) return true;
        if (slot != miningSlot(player, second, secondState, legacy)) return false;
        final ItemStack stack = player.getInventory().getItem(slot);
        if (stack.getDestroySpeed(firstState) > 1 && stack.getDestroySpeed(secondState) > 1) return true;

        // With no useful tools, every block would otherwise match the selected slot.
        for (final Item item : new Item[]{Items.SHEARS, Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE,
                Items.DIAMOND_SHOVEL, Items.DIAMOND_HOE, Items.DIAMOND_SWORD}) {
            final Tool tool = item.components().get(DataComponents.TOOL);
            if (tool == null) continue;
            final boolean minesFirst = tool.getMiningSpeed(firstState) > 1;
            final boolean minesSecond = tool.getMiningSpeed(secondState) > 1;
            if (minesFirst || minesSecond) return minesFirst && minesSecond;
        }
        return true;
    }

    private static boolean canKeepForBed(LocalPlayer player, BlockPos pos, BlockState state, int slot) {
        // Regular beds break at hand speed with any usable tool. Straw beds prefer a hoe.
        return state.getBlock() instanceof BedBlock && canMine(player, pos, state, player.getInventory().getItem(slot));
    }

    private static boolean canMine(LocalPlayer player, BlockPos pos, BlockState state, ItemStack stack) {
        return !stack.has(DataComponents.PIERCING_WEAPON) && stack.canDestroyBlock(state, player.level(), pos, player);
    }

    private static int miningSlot(LocalPlayer player, BlockPos pos, BlockState state, @Nullable LegacyMining legacy) {
        final Inventory inventory = player.getInventory();
        final int best = bestSlot(inventory, state, legacy);
        // A spear wins hand-speed ties on beds, but vanilla never continues a break with it.
        // Creative also disallows mining with some weapons. An empty hand works for both.
        for (int i = 0; i < Inventory.SELECTION_SIZE; i++) {
            final int slot = (best + i) % Inventory.SELECTION_SIZE;
            if (canMine(player, pos, state, inventory.getItem(slot))) return slot;
        }
        return best;
    }

    static int bestSlot(Inventory inventory, BlockState state, @Nullable LegacyMining legacy) {
        final int selected = inventory.getSelectedSlot();
        final ItemStack held = inventory.getSelectedItem().isBroken() ? ItemStack.EMPTY : inventory.getSelectedItem();
        int best = selected;
        boolean harvests = canHarvest(held, state);
        double speed = miningSpeed(held, state, legacy);
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            final ItemStack stack = inventory.getItem(slot);
            if (slot == selected || stack.isEmpty() || stack.isBroken()) continue;

            final boolean correct = canHarvest(stack, state);
            final double candidate = miningSpeed(stack, state, legacy);
            if (correct && !harvests || correct == harvests && candidate > speed) {
                best = slot;
                harvests = correct;
                speed = candidate;
            }
        }
        return best;
    }

    private static boolean canHarvest(ItemStack stack, BlockState state) {
        // Axes break these faster, but only shears drop the block.
        if (state.is(Blocks.VINE) || state.is(Blocks.GLOW_LICHEN)) return stack.is(Items.SHEARS);
        return !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
    }

    private static double miningSpeed(ItemStack stack, BlockState state, @Nullable LegacyMining legacy) {
        final float speed = stack.getDestroySpeed(state);
        if (legacy != null) {
            // Through 1.4.7 Efficiency applied to any harvestable block, even at hand speed.
            if (legacy.allHarvestable() && state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state)) {
                return 1;
            }
            return speed > 1 || legacy.allHarvestable() ? speed + legacy.bonus(stack) : speed;
        }
        if (speed <= 1) return speed;

        final MutableDouble efficiency = new MutableDouble();
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.MINING_EFFICIENCY)) {
                efficiency.add(modifier.amount());
            }
        });
        return speed + efficiency.doubleValue();
    }

    record LegacyMining(Holder<Enchantment> efficiency, boolean allHarvestable) {
        private static @Nullable LegacyMining forPlayer(LocalPlayer player) {
            if (!FabricLoader.getInstance().isModLoaded("viafabricplus")) return null;
            try {
                final ProtocolVersion version = ViaFabricPlus.api().targetVersion();
                // Via groups 1.20.5 and 1.20.6 under the same protocol.
                if (version.newerThan(ProtocolVersion.v1_20_5)) return null;
                return new LegacyMining(player.registryAccess().getOrThrow(Enchantments.EFFICIENCY),
                        version.olderThanOrEqualTo(LegacyProtocolVersion.r1_4_6tor1_4_7));
            } catch (RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        private double bonus(ItemStack stack) {
            final int level = stack.getEnchantments().getLevel(efficiency);
            return level == 0 ? 0 : level * level + 1;
        }

        boolean mine(AttributeInstance attribute, ItemStack tool, BooleanSupplier attack) {
            // ViaFabricPlus samples the visible hand at level tick start. Scope its emulated
            // base to the selected tool while vanilla and Via run their own mining logic.
            final double previous = attribute.getBaseValue();
            final double bonus = bonus(tool);
            if (previous == bonus || attribute.hasModifier(EFFICIENCY)) return attack.getAsBoolean();

            attribute.setBaseValue(bonus);
            try {
                return attack.getAsBoolean();
            } finally {
                attribute.setBaseValue(previous);
            }
        }
    }
}
