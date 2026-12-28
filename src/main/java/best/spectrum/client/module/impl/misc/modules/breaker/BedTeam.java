/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.misc.modules.breaker;

import best.spectrum.client.util.chat.TeamName;
import com.viaversion.viafabricplus.ViaFabricPlus;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ColorCollection;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.TeamColor;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;

record BedTeam(@Nullable DyeColor color, boolean legacy) {
    static final BedTeam NONE = new BedTeam(null, false);
    private static final ColorCollection<Integer> DYES = ColorCollection.VALUES.map(
            dye -> DyedItemColor.applyDyes((DyedItemColor) null, List.of(dye)).rgb() & 0xffffff);

    static BedTeam of(LocalPlayer player) {
        final PlayerInfo info = player.connection.getPlayerInfo(player.getUUID());
        final TeamName tab = TeamName.parse(info == null ? null : info.getTabListDisplayName(),
                player.getScoreboardName());
        DyeColor color = identify(player.getTeam(), TeamName.of(player), tab);
        if (color == null) {
            DyedItemColor armor = player.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.DYED_COLOR);
            if (armor == null) {
                armor = player.getItemBySlot(EquipmentSlot.CHEST).get(DataComponents.DYED_COLOR);
            }
            if (armor != null) {
                color = armorColor(armor.rgb() & 0xffffff);
            }
        }
        return color == null ? NONE : new BedTeam(color, usesLegacyBeds(player));
    }

    private static boolean usesLegacyBeds(LocalPlayer player) {
        if (!FabricLoader.getInstance().isModLoaded("viafabricplus")) return false;
        try {
            final ProtocolVersion version = ViaFabricPlus.api().protocolTranslation()
                    .targetVersion(player.connection.getConnection());
            return version != null && version.isKnown() && version.olderThan(ProtocolVersion.v1_12);
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    static @Nullable DyeColor identify(@Nullable PlayerTeam team, TeamName name, TeamName tab) {
        // Hypixel's team letter survives ranks, nicknames and localized team names.
        if (name.tag() != null) return label(name.tag());
        if (tab.tag() != null) return label(tab.tag());
        if (team != null) {
            final DyeColor prefix = label(team.getPlayerPrefix().getString());
            if (prefix != null) return prefix;
            final TeamColor color = team.getColor().orElse(null);
            if (color != null) return formatting(color);
            final DyeColor id = label(team.getName());
            if (id != null) return id;
            final DyeColor display = label(team.getDisplayName().getString());
            if (display != null) return display;
        }
        final TextColor color = name.color() != null ? name.color() : tab.color();
        if (color != null) {
            for (final TeamColor value : TeamColor.VALUES) {
                if (value.rgb() == color.getValue()) return formatting(value);
            }
        }
        return null;
    }

    private static @Nullable DyeColor label(String text) {
        final String label = ChatFormatting.stripFormatting(text).trim().toLowerCase(Locale.ROOT)
                .replace("[", "").replace("]", "").replace(' ', '_');
        return switch (label) {
            case "r" -> DyeColor.RED;
            case "b" -> DyeColor.BLUE;
            case "g" -> DyeColor.LIME;
            case "y" -> DyeColor.YELLOW;
            case "a", "aqua" -> DyeColor.CYAN;
            case "w" -> DyeColor.WHITE;
            case "p" -> DyeColor.PINK;
            case "s", "silver", "grey" -> DyeColor.LIGHT_GRAY;
            default -> DyeColor.byName(label, null);
        };
    }

    private static DyeColor formatting(TeamColor color) {
        return switch (color) {
            case RED, DARK_RED -> DyeColor.RED;
            case BLUE, DARK_BLUE -> DyeColor.BLUE;
            case GREEN -> DyeColor.LIME;
            case DARK_GREEN -> DyeColor.GREEN;
            case AQUA, DARK_AQUA -> DyeColor.CYAN;
            case WHITE -> DyeColor.WHITE;
            case GRAY -> DyeColor.LIGHT_GRAY;
            case DARK_GRAY -> DyeColor.GRAY;
            case LIGHT_PURPLE -> DyeColor.PINK;
            case DARK_PURPLE -> DyeColor.PURPLE;
            case GOLD -> DyeColor.ORANGE;
            case YELLOW -> DyeColor.YELLOW;
            case BLACK -> DyeColor.BLACK;
        };
    }

    static @Nullable DyeColor armorColor(int rgb) {
        for (final DyeColor dye : DyeColor.VALUES) {
            if (DYES.pick(dye) == rgb) return dye;
        }
        return switch (rgb) {
            case 0xff0000 -> DyeColor.RED;
            case 0x0000ff -> DyeColor.BLUE;
            case 0x008000, 0x00ff00, 0x48cc18 -> DyeColor.LIME;
            case 0xffff00 -> DyeColor.YELLOW;
            case 0x00ffff -> DyeColor.CYAN;
            case 0xffffff -> DyeColor.WHITE;
            case 0x800080, 0xff00ff -> DyeColor.PINK;
            case 0x808080 -> DyeColor.LIGHT_GRAY;
            default -> null;
        };
    }

    boolean owns(BlockGetter world, BlockPos pos, BlockState state) {
        if (color == null || !(state.getBlock() instanceof BedBlock bed)) return false;
        if (!legacy) return matches(bed.getColor());

        // Before 1.12 all beds translate to the same color. Inspect the same defense around both halves.
        final BlockPos other = pos.relative(AbstractBedBlock.getConnectedDirection(state));
        int evidence = 0;
        for (final BlockPos near : BlockPos.betweenClosed(BlockPos.min(pos, other).offset(-1, 0, -1),
                BlockPos.max(pos, other).offset(1, 1, 1))) {
            final Block block = world.getBlockState(near).getBlock();
            for (final DyeColor dye : DyeColor.VALUES) {
                if (block == Blocks.WOOL.pick(dye) || block == Blocks.STAINED_GLASS.pick(dye)
                        || block == Blocks.DYED_TERRACOTTA.pick(dye)) {
                    evidence += matches(dye) ? 1 : -1;
                    break;
                }
            }
        }
        return evidence > 0;
    }

    private boolean matches(DyeColor dye) {
        return switch (color) {
            case LIME, GREEN -> dye == DyeColor.LIME || dye == DyeColor.GREEN;
            case CYAN, LIGHT_BLUE -> dye == DyeColor.CYAN || dye == DyeColor.LIGHT_BLUE;
            case GRAY, LIGHT_GRAY -> dye == DyeColor.GRAY || dye == DyeColor.LIGHT_GRAY;
            case PINK -> dye == DyeColor.PINK || dye == DyeColor.MAGENTA;
            default -> color == dye;
        };
    }
}
