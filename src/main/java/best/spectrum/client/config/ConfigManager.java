/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.config.ModuleProfileCodec.Profile;
import best.spectrum.client.config.ModuleProfileCodec.State;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.ClickGUI;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.ChatFormatter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpectrumClient.MOD_ID);
    private static final Pattern CONFIG_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final String JSON_EXTENSION = ".json";
    private static final char DEFAULT_PREFIX = '.';
    private static ConfigManager instance;

    private final ModuleManager modules;
    private final ModuleProfileCodec profiles;
    private final Path activeFile;
    private final Path clientFile;
    private final Path savedConfigs;
    private final ClickGUI clickGuiSettings;
    private final ClickGuiConfig clickGui;
    private final HUD hudModule;
    private final HudConfig hud;
    private char prefix = DEFAULT_PREFIX;

    ConfigManager(Path directory, ModuleManager modules) {
        this.modules = modules;
        profiles = new ModuleProfileCodec(modules);
        activeFile = directory.resolve("config.json");
        clientFile = directory.resolve("client.json");
        savedConfigs = directory.resolve("configs");
        clickGuiSettings = modules.find(ClickGUI.class).orElseThrow();
        clickGui = new ClickGuiConfig(directory.resolve("clickgui.json"), clickGuiSettings);
        hudModule = modules.find(HUD.class).orElseThrow();
        hud = new HudConfig(directory.resolve("hud.json"), hudModule);
    }

    public static void init() {
        if (instance == null) {
            final Path directory = FabricLoader.getInstance().getConfigDir().resolve(SpectrumClient.MOD_ID);
            instance = new ConfigManager(directory, ModuleManager.registerModules());
            instance.restoreStartup();
        }
    }

    public static ConfigManager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("Config manager has not been initialized");
        }
        return instance;
    }

    public static void saveOnShutdown() {
        if (instance != null) {
            instance.saveHudAndLog(false);
            instance.saveActiveAndLog();
            instance.saveClickGuiAndLog(false);
        }
    }

    public char prefix() {
        return prefix;
    }

    public ClickGUI clickGuiSettings() {
        return clickGuiSettings;
    }

    public ClickGuiState clickGuiState() {
        return clickGui.state();
    }

    public void rememberClickGuiState(ClickGuiState state) {
        clickGui.remember(state);
    }

    public void saveClickGuiState(ClickGuiState state) {
        rememberClickGuiState(state);
        saveHudAndLog(false);
        saveClickGuiAndLog(false);
    }

    public void saveConfig(String name) throws IOException {
        saveModules(savedConfigPath(name));
    }

    public LoadResult loadConfig(String name) throws IOException {
        final JsonObject encoded = JsonFile.read(savedConfigPath(name));
        final List<String> skipped = applyModules(profiles.decode(encoded, true));
        try {
            saveActive();
            return new LoadResult(skipped, null);
        } catch (IOException failure) {
            return new LoadResult(skipped, failure);
        }
    }

    public void removeConfig(String name) throws IOException {
        final Path file = savedConfigPath(name);
        JsonFile.requireRegularFile(file);
        Files.delete(file);
    }

    public List<String> listConfigs() throws IOException {
        try (final Stream<Path> files = Files.list(savedConfigs)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(JSON_EXTENSION))
                    .map(name -> name.substring(0, name.length() - JSON_EXTENSION.length()))
                    .filter(name -> CONFIG_NAME.matcher(name).matches())
                    .sorted()
                    .toList();
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    void restoreStartup() {
        try {
            Files.createDirectories(savedConfigs);
        } catch (IOException failure) {
            LOGGER.error("Could not create saved configs directory {}", savedConfigs, failure);
        }

        restoreClient();
        final JsonFile active = JsonFile.readForUpdate(activeFile);
        final JsonFile clickGuiFile = JsonFile.readForUpdate(clickGui.path());
        try {
            hud.restore(clickGuiFile.encoded().get(ClickGuiConfig.LEGACY_HUD),
                    legacyHudSettings(active));
        } catch (IOException failure) {
            LOGGER.error("Could not restore HUD config at {}", hud.path(), failure);
        }
        try {
            clickGui.restore(clickGuiFile, hud.isPersisted());
        } catch (IOException failure) {
            LOGGER.error("Could not restore ClickGUI config at {}", clickGui.path(), failure);
        }

        final Profile profile = profiles.decode(active.encoded(), true);
        applyModules(profile);
        if (active.needsRepair(profile.malformed()) || active.encoded().has(clickGuiSettings.id())
                || hud.isPersisted() && legacyHudSettings(active) != null) {
            try {
                writeModules(active, profile);
            } catch (IOException failure) {
                LOGGER.error("Could not write module config to {}", activeFile, failure);
            }
        }
    }

    private void restoreClient() {
        final JsonFile client = JsonFile.readForUpdate(clientFile);
        final JsonElement encodedPrefix = client.encoded().get("prefix");
        final Character savedPrefix = readPrefix(encodedPrefix);
        prefix = savedPrefix == null ? DEFAULT_PREFIX : savedPrefix;
        final boolean malformed = encodedPrefix != null && savedPrefix == null;
        if (client.needsRepair(malformed)) {
            client.encoded().addProperty("prefix", String.valueOf(prefix));
            try {
                client.write(malformed);
            } catch (IOException failure) {
                LOGGER.error("Could not write client settings to {}", clientFile, failure);
            }
        }
    }

    private Path savedConfigPath(String name) {
        if (name == null || !CONFIG_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Config names use a-z, 0-9, - or _.");
        }
        return savedConfigs.resolve(name + JSON_EXTENSION);
    }

    private JsonElement legacyHudSettings(JsonFile file) {
        return file.encoded().get(hudModule.id()) instanceof JsonObject hudEntry ? hudEntry.get("settings") : null;
    }

    private List<String> applyModules(Profile profile) {
        // Decode visits originals first, then clones in file order. Only the winner runs onEnable.
        final Map<Module, Module> owners = new HashMap<>();
        for (final State state : profile.states()) {
            if (state.enabled()) {
                owners.putIfAbsent(state.module().original(), state.module());
            }
        }

        modules.releaseAllKeybinds();
        modules.replaceClones(profile.states().stream().map(State::module).filter(Module::isClone).toList());
        for (final State state : profile.states()) {
            state.settings().forEach(Runnable::run);
        }

        final List<String> skipped = new ArrayList<>();
        for (final State state : profile.states()) {
            final Module module = state.module();
            if (!module.isToggleable()) continue;
            final Module owner = owners.get(module.original());
            if (owner != null && module != owner) continue;

            try {
                modules.setEnabled(module, owner != null);
            } catch (RuntimeException | Error failure) {
                LOGGER.error("Could not restore enabled state for module {}", module.id(), failure);
                skipped.add(module.name());
            }
        }
        return List.copyOf(skipped);
    }

    public Module cloneModule(Module source) {
        final Module clone = modules.createClone(source);
        ModuleProfileCodec.copySettings(source, clone);
        modules.addClone(clone);
        saveActiveAfterChange();
        return clone;
    }

    private void saveActiveAndLog() {
        try {
            saveActive();
        } catch (IOException failure) {
            LOGGER.error("Could not write module config to {}", activeFile, failure);
        }
    }

    public void saveActive() throws IOException {
        saveModules(activeFile);
    }

    public void saveAfterSettingChange(Module module, Setting<?> setting) {
        if (module == clickGuiSettings) {
            saveClickGuiAndLog(true);
        } else if (module == hudModule && setting != module.keybindSetting() && setting != module.keybindModeSetting()) {
            saveHudAndLog(true);
        } else {
            saveActiveAfterChange();
        }
    }

    private void saveClickGuiAndLog(boolean reportInChat) {
        try {
            clickGui.save(hud.isPersisted());
        } catch (IOException failure) {
            LOGGER.warn("Could not write ClickGUI config to {}", clickGui.path(), failure);
            if (reportInChat) {
                ChatFormatter.warning("Could not save ClickGUI settings. Retrying on the next save or on exit.");
            }
        }
    }

    private void saveHudAndLog(boolean reportInChat) {
        try {
            hud.save();
        } catch (IOException failure) {
            LOGGER.warn("Could not write HUD config to {}", hud.path(), failure);
            if (reportInChat) {
                ChatFormatter.warning("Could not save HUD settings. Retrying on the next save or on exit.");
            }
        }
    }

    public void saveActiveAfterChange() {
        try {
            saveActive();
        } catch (IOException failure) {
            LOGGER.warn("Could not write module config to {}", activeFile, failure);
            ChatFormatter.warning("Could not save the active config. Retrying on the next save or on exit.");
        }
    }

    private void saveModules(Path path) throws IOException {
        final JsonFile file = JsonFile.readForUpdate(path);
        writeModules(file, profiles.decode(file.encoded(), false));
    }

    private void writeModules(JsonFile file, Profile profile) throws IOException {
        file.encoded().remove(clickGuiSettings.id());
        if (hud.isPersisted() && file.encoded().get(hudModule.id()) instanceof JsonObject hudEntry) {
            hudEntry.remove("settings");
        }
        profiles.encode(file.encoded(), profile);
        file.write(profile.malformed());
    }

    private static Character readPrefix(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isString()) {
            final String text = value.getAsString();
            if (text.length() == 1) {
                final char candidate = text.charAt(0);
                if (candidate >= '!' && candidate <= '~' && candidate != '/' && !Character.isLetterOrDigit(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    public record LoadResult(List<String> skippedTransitions, IOException activeWriteFailure) {
    }
}
