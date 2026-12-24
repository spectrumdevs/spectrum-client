/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules;

import best.spectrum.client.alt.HypixelBan;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.setting.EnumSetting;
import net.minecraft.ChatFormatting;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.SingleKeyCache;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

public final class AntiBot extends Module {
    private static final SingleKeyCache<String, Boolean> HYPIXEL_SERVER = new SingleKeyCache<>(
            address -> HypixelBan.isHypixel(ServerAddress.parseString(address).getHost()));

    private enum Mode {
        HYPIXEL
    }

    private final EnumSetting<Mode> mode = EnumSetting.builder("mode", Mode.class)
            .description("NPC detection mode")
            .defaultValue(Mode.HYPIXEL)
            .build();

    public AntiBot() {
        super("AntiBot", "Prevent Aura and Backtrack from targeting NPCs");
        addSettings(mode);
    }

    public static boolean isBot(LocalPlayer player, Entity target) {
        final AntiBot antiBot = ModuleManager.getInstance().active(AntiBot.class).orElse(null);
        if (antiBot == null) return false;

        final ServerData server = player.connection.getServerData();
        if (server == null) return false;
        return switch (antiBot.mode.get()) {
            case HYPIXEL -> HYPIXEL_SERVER.getValue(server.ip) && isHypixelNpc(player, target);
        };
    }

    private static boolean isHypixelNpc(LocalPlayer player, Entity target) {
        if (target instanceof Player other) {
            final UUID id = other.getUUID();
            return isNpcProfile(id, other.tickCount, player.connection.getPlayerInfo(id) != null)
                    || isNpcLabel(other.getDisplayName());
        }
        if (!(target instanceof Mob)) return false;
        if (isNpcLabel(target.getCustomName())) return true;

        // Bed Wars can put the shop label on a separate hologram above a mob skin.
        final AABB column = AABB.ofSize(target.position().add(0, 1.5, 0), 0.6, 3.5, 0.6);
        return !target.level().getEntities(target, column, entity -> switch (entity) {
            case ArmorStand stand -> isNpcLabel(stand.getCustomName());
            case Display.TextDisplay text when text.textRenderState() != null -> isNpcLabel(text.textRenderState().text());
            default -> false;
        }).isEmpty();
    }

    static boolean isNpcProfile(UUID id, int age, boolean hasPlayerInfo) {
        // Nicked players can use v1. Allow one second for player info to arrive after spawn.
        return id.version() == 2 || id.version() == 3 || age >= 20 && !hasPlayerInfo;
    }

    static boolean isNpcLabel(@Nullable Component name) {
        if (name == null) return false;
        final String label = ChatFormatting.stripFormatting(name.getString()).strip();
        return label.startsWith("[NPC]") || switch (label) {
            case "ITEM SHOP", "SOLO UPGRADES", "TEAM UPGRADES", "RIGHT CLICK", "RIGHT CLICK!" -> true;
            default -> false;
        };
    }
}
