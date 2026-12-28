/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.player.modules;

import best.spectrum.client.event.BlockInteractionEvent.Action;
import best.spectrum.client.event.Subscribe;
import best.spectrum.client.event.WorldChangeEvent;
import best.spectrum.client.mixin.KeyMappingAccessor;
import best.spectrum.client.mixin.MultiPlayerGameModeInvoker;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.IntSetting;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.raphimc.vialegacy.api.LegacyProtocolVersion;
import org.apache.commons.lang3.mutable.MutableBoolean;
import org.apache.commons.lang3.mutable.MutableDouble;
import org.apache.commons.lang3.mutable.MutableObject;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.BooleanSupplier;

public final class AutoTool extends Module {
    private static final Identifier EFFICIENCY = Identifier.withDefaultNamespace("enchantment.efficiency/mainhand");
    private static final int EFFICIENCY_SYNC_TICKS = 5;

    private final EnumSetting<Mode> swap = HotbarManager.swapSetting(Mode.SILENT, this::release);
    private final IntSetting tickDelay = IntSetting.builder("tick-delay")
            .description("Ticks between switching tools and mining")
            .defaultValue(0).bounds(0, 20).step(1).unit(" ticks")
            .visibleWhen(() -> swap.get() != Mode.NONE)
            .build();

    private int toolSlot = Inventory.NOT_FOUND_INDEX;
    private int visibleSlot;
    private int tickStartSlot = Inventory.NOT_FOUND_INDEX;
    private int switchTick;
    private int readyTick;

    public AutoTool() {
        super("AutoTool", "Select the best tool for the block you mine");
        addSettings(swap, tickDelay);
    }

    public boolean mine(Minecraft minecraft, Action action, BooleanSupplier attack) {
        if (swap.get() == Mode.NONE) return attack.getAsBoolean();
        final LocalPlayer player = minecraft.player;
        if (!(minecraft.hitResult instanceof BlockHitResult hit) || player.isSpectator()
                || player.getAbilities().instabuild) {
            release();
            return attack.getAsBoolean();
        }

        final BlockPos pos = hit.getBlockPos();
        final BlockState state = minecraft.level.getBlockState(pos);
        if (hit.getType() == HitResult.Type.MISS || state.isAir()) {
            // Stop the old break without re-equipping the sword between targets.
            if (hasTool() && minecraft.gameMode.isDestroying()) {
                minecraft.gameMode.stopDestroyBlock();
            }
            return attack.getAsBoolean();
        }
        if (state.getDestroySpeed(minecraft.level, pos) < 0) {
            release();
            return attack.getAsBoolean();
        }

        final Inventory inventory = player.getInventory();
        final LegacyMining legacy = LegacyMining.forPlayer(player);
        final int slot = bestSlot(inventory, state, legacy);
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
        visibleSlot = swap.get() == Mode.SILENT ? selected : slot;
        final boolean ready = ready(carried, slot, player.tickCount);
        final boolean coolingDown = action == Action.CONTINUE_DESTROY && gameMode.spectrum$destroyDelay() > 0;
        final BooleanSupplier mine = () -> {
            gameMode.spectrum$ensureHasSentCarriedItem();
            if (coolingDown) return attack.getAsBoolean();
            if (!ready) return false;
            if (legacy != null) {
                return legacy.mine(player.getAttribute(Attributes.MINING_EFFICIENCY), inventory.getSelectedItem(), attack);
            }
            return !waitingForEfficiency(player, state, pos) && attack.getAsBoolean();
        };
        if (slot == selected) return mine.getAsBoolean();

        // A successful slot change can lead to a multi-tick break, for which startAttack returns false.
        final MutableBoolean result = new MutableBoolean();
        final boolean success = HotbarManager.getInstance().use(this, inventory, slot, swap.get(), false,
                () -> true, () -> {
                    result.setValue(mine.getAsBoolean());
                    return true;
                });
        if (!success) {
            release();
        }
        return result.booleanValue();
    }

    boolean ready(int carried, int slot, int tick) {
        if (toolSlot != slot) {
            toolSlot = slot;
            switchTick = tick;
            readyTick = slot == carried ? tick : tick + tickDelay.get();
        }
        return tick >= readyTick;
    }

    private boolean waitingForEfficiency(LocalPlayer player, BlockState state, BlockPos pos) {
        // Some servers never sync the modifier. Fall back to vanilla after one normal break cooldown.
        if (player.tickCount - switchTick >= EFFICIENCY_SYNC_TICKS) return false;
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

    public boolean hasTool() {
        return toolSlot != Inventory.NOT_FOUND_INDEX;
    }

    public boolean keepTool(Minecraft minecraft) {
        tickStartSlot = ((MultiPlayerGameModeInvoker) minecraft.gameMode).spectrum$carriedIndex();
        if (!hasTool()) return false;
        // Swapping hands bypasses vanilla's usual slot sync before an interaction.
        if (!minecraft.options.keyAttack.isDown() || minecraft.gui.screen() != null || minecraft.player.isUsingItem()
                || minecraft.player.getInventory().getSelectedSlot() != visibleSlot
                || minecraft.hitResult == null || minecraft.hitResult.getType() == HitResult.Type.ENTITY
                || ((KeyMappingAccessor) minecraft.options.keyDrop).spectrum$pendingClicks() > 0
                || ((KeyMappingAccessor) minecraft.options.keySwapOffhand).spectrum$pendingClicks() > 0) {
            release();
            return false;
        }
        return swap.get() == Mode.SILENT;
    }

    @Subscribe
    private void onWorldChange(WorldChangeEvent event) {
        toolSlot = Inventory.NOT_FOUND_INDEX;
        tickStartSlot = Inventory.NOT_FOUND_INDEX;
    }

    @Override
    protected void onDisable() {
        release();
    }

    private void release() {
        if (!hasTool()) return;
        toolSlot = Inventory.NOT_FOUND_INDEX;

        // With a spear back in hand, vanilla returns before stopping the previous break.
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameMode != null && minecraft.gameMode.isDestroying() && minecraft.player != null
                && minecraft.player.getMainHandItem().has(DataComponents.PIERCING_WEAPON)) {
            minecraft.gameMode.stopDestroyBlock();
        }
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
