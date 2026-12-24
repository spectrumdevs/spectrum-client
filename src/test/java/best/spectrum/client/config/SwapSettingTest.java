/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.TestModules;
import best.spectrum.client.module.impl.client.ClientRegistry;
import best.spectrum.client.module.impl.player.PlayerRegistry;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.inventory.HotbarManager.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SwapSettingTest {
    private final ModuleManager modules = TestModules.create(new ClientRegistry(), new PlayerRegistry());

    @AfterEach
    void unregisterModules() {
        modules.modules().forEach(EventManager.getInstance()::unregister);
    }

    @Test
    void modulesOfferTheSameModesAndKeepTheirDefaults() {
        for (final String id : List.of("auto-tool", "auto-mlg", "clutch")) {
            final EnumSetting<?> swap = (EnumSetting<?>) setting(id, "swap");
            assertEquals(List.of(Mode.NORMAL, Mode.SILENT, Mode.NONE), swap.choices());
            assertEquals(id.equals("clutch") ? Mode.NORMAL : Mode.SILENT, swap.get());
        }
    }

    @Test
    void profilesAndClonesKeepTheirSwapSelectionOnSave(@TempDir Path directory) throws IOException {
        final ConfigManager config = new ConfigManager(directory, modules);
        final Path file = directory.resolve("config.json");
        Files.writeString(file, """
                {
                  "auto-tool": {"settings": {"swap": "NONE", "tick-delay": 12}},
                  "auto-mlg": {"settings": {"swap": "NONE"}},
                  "clutch": {"settings": {"swap": "NONE"}},
                  "clones": [
                    {"source": "clutch", "number": 1, "settings": {"swap": "NORMAL"}},
                    {"source": "clutch", "number": 2, "settings": {"swap": "SILENT"}}
                  ]
                }
                """);

        config.restoreStartup();
        config.saveActive();
        config.restoreStartup();

        assertEquals(Mode.NONE, setting("clutch", "swap").get());
        assertEquals(Mode.NORMAL, setting("clutch-1", "swap").get());
        assertEquals(Mode.SILENT, setting("clutch-2", "swap").get());
        assertEquals(Mode.NONE, setting("auto-mlg", "swap").get());
        assertFalse(setting("auto-mlg", "swap-back").isVisible());
        assertEquals(Mode.NONE, setting("auto-tool", "swap").get());
        assertFalse(setting("auto-tool", "tick-delay").isVisible());
        assertEquals(12, setting("auto-tool", "tick-delay").get());
    }

    private Setting<?> setting(String module, String id) {
        return modules.find(module).orElseThrow().groups().stream().flatMap(group -> group.settings().stream())
                .filter(setting -> setting.id().equals(id)).findFirst().orElseThrow();
    }
}
