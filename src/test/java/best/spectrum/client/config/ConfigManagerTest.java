/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.TestModules;
import best.spectrum.client.module.impl.client.ClientRegistry;
import best.spectrum.client.module.setting.BooleanSetting;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigManagerTest {
    @TempDir
    Path directory;

    private final ModuleManager modules = TestModules.create(new ClientRegistry(), new ProbeRegistry());
    private ConfigManager config;
    private Path active;

    @BeforeEach
    void setUp() {
        config = new ConfigManager(directory, modules);
        active = directory.resolve("config.json");
    }

    @AfterEach
    void unregisterModules() {
        modules.modules().forEach(EventManager.getInstance()::unregister);
    }

    @Test
    void savingDuringAPreviewKeepsTheCommittedValueOnDisk() throws IOException {
        config.restoreStartup();
        final Probe probe = modules.find(Probe.class).orElseThrow();
        probe.option.set(true);
        probe.option.preview(false);
        config.saveActive();

        assertFalse(probe.option.get());
        config.restoreStartup();
        assertTrue(probe.option.get());
    }

    @Test
    void repairsBadValuesAndKeepsUnknownSettingsAndOriginalBackup() throws IOException {
        final String damaged = """
                {
                  "probe": {"enabled": "invalid", "settings": {"future": 42}}
                }
                """;
        Files.writeString(active, damaged);

        config.restoreStartup();

        final JsonObject repaired = JsonFile.read(active);
        final JsonObject original = repaired.getAsJsonObject("probe");
        assertFalse(original.get("enabled").getAsBoolean());
        assertEquals(42, original.getAsJsonObject("settings").get("future").getAsInt());
        assertEquals(damaged, readOnlyBackup());
    }

    @Test
    void unreadableActiveFileIsBackedUpButInvalidNamedProfileIsLeftUntouched() throws IOException {
        Files.writeString(active, "{");

        config.restoreStartup();

        assertEquals("{", readOnlyBackup());
        assertTrue(JsonFile.read(active).has("probe"));
        final Path profile = directory.resolve("configs/broken.json");
        Files.writeString(profile, "{");
        assertThrows(IOException.class, () -> config.loadConfig("broken"));
        assertEquals("{", Files.readString(profile));
    }

    private String readOnlyBackup() throws IOException {
        try (final Stream<Path> paths = Files.list(directory)) {
            final List<Path> backups = paths.filter(path -> path.toString().endsWith(".bak")).toList();
            assertEquals(1, backups.size());
            return Files.readString(backups.getFirst());
        }
    }

    private static final class ProbeRegistry extends ModuleRegistry {
        ProbeRegistry() {
            super(ModuleCategory.MISC);
            register(new Probe());
        }
    }

    private static final class Probe extends Module {
        private final BooleanSetting option = BooleanSetting.builder("option").build();

        Probe() {
            super("Probe", "Exercise module profile settings.");
            addSettings(option);
        }
    }
}
