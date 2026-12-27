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
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.BooleanSetting;
import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudWidget;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigManagerTest {
    @TempDir
    Path directory;

    private final List<String> enabled = new ArrayList<>();
    private final ModuleManager modules = TestModules.create(new ClientRegistry(), new ProbeRegistry(enabled));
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
    void enabledOriginalWinsBeforeAnyCloneCallbacks() throws IOException {
        Files.writeString(active, """
                {
                  "clones": [{"source": "probe", "number": 2, "enabled": true}],
                  "probe": {"enabled": true}
                }
                """);

        config.restoreStartup();

        assertEquals(List.of("probe"), enabled);
        assertFalse(modules.find("probe-2").orElseThrow().isEnabled());
    }

    @Test
    void namedProfileEnablesOnlyTheFirstEnabledCloneInFileOrder() throws IOException {
        config.restoreStartup();
        Files.writeString(directory.resolve("configs/legacy.json"), """
                {
                  "clones": [
                    {"source": "probe", "number": 3, "enabled": false},
                    {"source": "probe", "number": 9, "enabled": true},
                    {"source": "probe", "number": 1, "enabled": true}
                  ]
                }
                """);

        config.loadConfig("legacy");

        assertEquals(List.of("probe-9"), enabled);
        assertEquals("probe-9", modules.active(Probe.class).orElseThrow().id());
        final JsonObject sibling = JsonFile.read(active).getAsJsonArray("clones").get(2).getAsJsonObject();
        assertFalse(sibling.get("enabled").getAsBoolean());
    }

    @Test
    void activeCloneKeepsIndependentSettingsAndBindAcrossReload() throws IOException {
        config.restoreStartup();
        final Probe original = modules.find(Probe.class).orElseThrow();
        original.option.set(true);
        final Module clone = config.cloneModule(original);
        original.option.set(false);
        final Keybind bind = new Keybind(InputConstants.getKey("key.keyboard.f"), InputConstants.MOD_CONTROL);
        modules.setKeybind(clone, bind);
        clone.keybindModeSetting().set(Keybind.Mode.HOLD);
        modules.setEnabled(clone, true);
        config.saveActive();

        config.restoreStartup();

        final Probe restored = modules.active(Probe.class).orElseThrow();
        assertNotSame(clone, restored);
        assertEquals(clone.id(), restored.id());
        assertFalse(clone.isEnabled());
        assertTrue(restored.option.get());
        assertEquals(bind, restored.keybind());
        assertEquals(Keybind.Mode.HOLD, restored.keybindModeSetting().get());
        assertFalse(original.option.get());
        assertEquals(Keybind.UNBOUND, original.keybind());
        assertEquals(Keybind.Mode.TOGGLE, original.keybindModeSetting().get());
    }

    @Test
    void legacyBindsDefaultToToggleAndSavingDuringAHoldKeepsItTemporary() throws IOException {
        Files.writeString(active, """
                {"probe": {"keybind": {"key": "key.keyboard.f", "modifiers": []}}}
                """);
        final Probe probe = modules.find(Probe.class).orElseThrow();
        probe.keybindModeSetting().set(Keybind.Mode.HOLD);
        config.restoreStartup();
        assertEquals(Keybind.Mode.TOGGLE, probe.keybindModeSetting().get());
        assertTrue(probe.keybind().isBound());

        probe.keybindModeSetting().set(Keybind.Mode.HOLD);
        modules.dispatchKeybind(probe.keybind());
        config.saveActive();
        assertTrue(probe.isEnabled());
        assertFalse(JsonFile.read(active).getAsJsonObject("probe").get("enabled").getAsBoolean());
        config.restoreStartup();
        assertFalse(probe.isEnabled());
        assertFalse(modules.isHeld(probe));
        assertEquals(Keybind.Mode.HOLD, probe.keybindModeSetting().get());
    }

    @Test
    void hudBindChangesSaveToTheModuleProfile() throws IOException {
        config.restoreStartup();
        final Module hud = modules.find("hud").orElseThrow();
        hud.keybindModeSetting().set(Keybind.Mode.HOLD);
        config.saveAfterSettingChange(hud, hud.keybindModeSetting());
        assertEquals("HOLD", JsonFile.read(active).getAsJsonObject("hud").get("keybind-mode").getAsString());
        hud.keybindSetting().set(new Keybind(InputConstants.getKey("key.keyboard.h"), 0));
        config.saveAfterSettingChange(hud, hud.keybindSetting());
        final JsonObject saved = JsonFile.read(active).getAsJsonObject("hud");
        assertEquals("key.keyboard.h", saved.getAsJsonObject("keybind").get("key").getAsString());
        assertFalse(saved.has("settings"));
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
                  "probe": {"enabled": "invalid", "settings": {"future": 42}},
                  "clones": [{"source": "probe", "number": 7, "settings": {"future": 11}}]
                }
                """;
        Files.writeString(active, damaged);

        config.restoreStartup();

        final JsonObject repaired = JsonFile.read(active);
        final JsonObject original = repaired.getAsJsonObject("probe");
        final JsonObject clone = repaired.getAsJsonArray("clones").get(0).getAsJsonObject();
        assertFalse(original.get("enabled").getAsBoolean());
        assertEquals(42, original.getAsJsonObject("settings").get("future").getAsInt());
        assertEquals(11, clone.getAsJsonObject("settings").get("future").getAsInt());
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

    @Test
    void malformedNamedProfileLeavesActiveCloneAndFileUntouched() throws IOException {
        config.restoreStartup();
        final Module clone = config.cloneModule(modules.find(Probe.class).orElseThrow());
        modules.setEnabled(clone, true);
        config.saveActive();
        final String before = Files.readString(active);
        Files.writeString(directory.resolve("configs/damaged.json"), """
                {"clones": "oops", "probe": {"enabled": 1}}
                """);

        assertThrows(IOException.class, () -> config.loadConfig("damaged"));
        assertEquals(clone, modules.active(Probe.class).orElseThrow());
        assertEquals(before, Files.readString(active));
    }

    @Test
    void savesWidgetFlowAndRetainsWidgetsFromAbsentMods() throws IOException {
        final Path file = directory.resolve("hud.json");
        Files.writeString(file, """
                {
                  "settings": {"margin": 22},
                  "order": ["xaero", "logo"],
                  "widgets": {
                    "xaero": {"visible": true},
                    "logo": {"visible": true, "region": "TOP_LEFT", "flow": "ROW"}
                  }
                }
                """);

        config.restoreStartup();
        final HudWidget logo = modules.find(HUD.class).orElseThrow().layout().widgets().stream()
                .filter(widget -> widget.id().equals("logo")).findFirst().orElseThrow();
        assertEquals(Flow.ROW, logo.placement().flow());
        logo.place(logo.placement().withFlow(Flow.COLUMN));
        config.saveClickGuiState(config.clickGuiState());

        final JsonObject hud = JsonFile.read(file);
        assertEquals(22, hud.getAsJsonObject("settings").get("margin").getAsInt());
        assertEquals("xaero", hud.getAsJsonArray("order").get(0).getAsString());
        assertTrue(hud.getAsJsonObject("widgets").getAsJsonObject("xaero").get("visible").getAsBoolean());
        assertEquals("COLUMN", hud.getAsJsonObject("widgets").getAsJsonObject("logo").get("flow").getAsString());
    }

    private String readOnlyBackup() throws IOException {
        try (final Stream<Path> paths = Files.list(directory)) {
            final List<Path> backups = paths.filter(path -> path.toString().endsWith(".bak")).toList();
            assertEquals(1, backups.size());
            return Files.readString(backups.getFirst());
        }
    }

    private static final class ProbeRegistry extends ModuleRegistry {
        ProbeRegistry(List<String> enabled) {
            super(ModuleCategory.MISC);
            register(() -> new Probe(enabled));
        }
    }

    private static final class Probe extends Module {
        private final List<String> enabled;
        private final BooleanSetting option = BooleanSetting.builder("option").build();

        Probe(List<String> enabled) {
            super("Probe", "Record which copy is enabled.");
            this.enabled = enabled;
            addSettings(option);
        }

        @Override
        protected void onEnable() {
            enabled.add(id());
        }
    }
}
