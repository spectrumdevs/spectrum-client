/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module.impl.combat.modules.backtrack;

import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.module.setting.ColorSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.FloatSetting;
import best.spectrum.client.module.setting.IntSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BacktrackTest {
    private final Backtrack backtrack = new Backtrack();

    @Test
    void preservesAttackModeAndTimingDefaults() {
        assertFalse(backtrack.enabledByDefault());
        final SettingGroup general = backtrack.groups().getFirst();
        final IntSetting delay = (IntSetting) setting(general, "delay");
        final FloatSetting min = (FloatSetting) setting(general, "min-distance");
        final FloatSetting max = (FloatSetting) setting(general, "max-distance");
        final IntSetting cooldown = (IntSetting) setting(general, "cooldown");
        final EnumSetting<?> mode = (EnumSetting<?>) setting(general, "target-mode");
        assertEquals(List.of(0, 150, 1000), List.of(delay.min(), delay.get(), delay.max()));
        assertEquals(List.of(0F, 1F, 8F), List.of(min.min(), min.get(), min.max()));
        assertEquals(List.of(1F, 4F, 8F), List.of(max.min(), max.get(), max.max()));
        assertEquals(List.of(0, 5, 40), List.of(cooldown.min(), cooldown.get(), cooldown.max()));
        assertEquals("ATTACK", mode.get().name());
        assertEquals(List.of("ATTACK", "RANGE"), mode.choices().stream().map(Enum::name).toList());
        assertFalse(general.settings().stream().anyMatch(setting -> setting.id().equals("bot-check")));
        for (final String id : List.of("weapons-only", "disable-on-hit", "teams")) {
            assertTrue(((BooleanSetting) setting(general, id)).get());
        }
        assertFalse(((BooleanSetting) setting(general, "mouse-down")).get());
        assertFalse(((BooleanSetting) setting(general, "walls")).get());
        assertEquals("150ms", backtrack.hudSuffix());
        delay.set(300);
        assertEquals("300ms", backtrack.hudSuffix());
    }

    @Test
    void ghostUsesTheOriginalColorsAndSupportsOutlineOnly() {
        final SettingGroup render = backtrack.groups().getLast();
        assertEquals("render", render.id());
        final BooleanSetting show = (BooleanSetting) setting(render, "show-position");
        final BooleanSetting filled = (BooleanSetting) setting(render, "filled");
        final ColorSetting fill = (ColorSetting) setting(render, "fill-color");
        final ColorSetting outline = (ColorSetting) setting(render, "outline-color");
        assertTrue(show.get());
        assertTrue(filled.get());
        assertEquals(0x3fff3c3c, fill.get().argb());
        assertEquals(0xb4ff3c3c, outline.get().argb());
        filled.set(false);
        assertFalse(fill.isVisible());
        assertTrue(outline.isVisible());
        show.set(false);
        assertFalse(filled.isVisible());
        assertFalse(outline.isVisible());
    }

    @Test
    void ghostIncludesExactlySixBodyPartsForBothArmWidths() {
        for (final PlayerModelType type : PlayerModelType.values()) {
            final Map<String, ModelPart.Cube> parts = new HashMap<>();
            BacktrackGhost.model(type).root().visit(new PoseStack(), (pose, path, index, cube) -> {
                assertEquals(0, index);
                parts.put(path, cube);
            });
            assertEquals(Set.of("/head", "/body", "/left_arm", "/right_arm", "/left_leg", "/right_leg"),
                    parts.keySet());
            final ModelPart.Cube arm = parts.get("/right_arm");
            assertEquals(type == PlayerModelType.SLIM ? 3F : 4F, arm.maxX - arm.minX);
        }
    }

    @Test
    void markerIsContinuousAcrossTicksAndSnapsAtEightBlocks() {
        final BacktrackGhost ghost = new BacktrackGhost(Vec3.ZERO);
        ghost.update(new Vec3(2, 0, 0));
        assertEquals(0.25, ghost.position(0.5F).x);
        final Vec3 end = ghost.position(1);
        ghost.update(new Vec3(4, 0, 0));
        assertEquals(end, ghost.position(0));
        assertEquals(2, ghost.position(0.5F).x);
        final Vec3 teleport = new Vec3(4, 8, 0);
        ghost.update(teleport);
        assertEquals(teleport, ghost.position(0));
        assertEquals(teleport, ghost.position(1));
    }

    private static Setting<?> setting(SettingGroup group, String id) {
        return group.settings().stream().filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }
}
