/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.ClickGUI;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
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
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class ConfigManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpectrumClient.MOD_ID);
    private static final Pattern CONFIG_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final String JSON_EXTENSION = ".json";
    private static final char DEFAULT_PREFIX = '.';
    private static ConfigManager instance;

    private final ModuleManager modules;
    private final Path activeFile;
    private final Path clientFile;
    private final Path savedConfigs;
    private final ClickGUI clickGuiSettings;
    private final ClickGuiConfig clickGui;
    private char prefix = DEFAULT_PREFIX;

    private ConfigManager(Path directory, ModuleManager modules) {
        this.modules = modules;
        activeFile = directory.resolve("config.json");
        clientFile = directory.resolve("client.json");
        savedConfigs = directory.resolve("configs");
        clickGuiSettings = modules.find(ClickGUI.class).orElseThrow();
        clickGui = new ClickGuiConfig(directory.resolve("clickgui.json"), clickGuiSettings);
    }

    public static void init() {
        if (instance == null) {
            Path directory = FabricLoader.getInstance().getConfigDir().resolve(SpectrumClient.MOD_ID);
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
        saveClickGuiAndLog(false);
    }

    public void saveConfig(String name) throws IOException {
        saveModules(savedConfigPath(name));
    }

    public LoadResult loadConfig(String name) throws IOException {
        JsonObject encoded = JsonFile.read(savedConfigPath(name));
        List<String> skipped = applyModules(decodeModules(encoded));
        try {
            saveActive();
            return new LoadResult(skipped, null);
        } catch (IOException failure) {
            return new LoadResult(skipped, failure);
        }
    }

    public void removeConfig(String name) throws IOException {
        Path file = savedConfigPath(name);
        JsonFile.requireRegularFile(file);
        Files.delete(file);
    }

    public List<String> listConfigs() throws IOException {
        try (Stream<Path> files = Files.list(savedConfigs)) {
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

    private void restoreStartup() {
        try {
            Files.createDirectories(savedConfigs);
        } catch (IOException failure) {
            LOGGER.error("Could not create saved configs directory {}", savedConfigs, failure);
        }

        restoreClient();
        try {
            clickGui.restore();
        } catch (IOException failure) {
            LOGGER.error("Could not restore ClickGUI config at {}", clickGui.path(), failure);
        }

        JsonFile active = JsonFile.readForUpdate(activeFile);
        ModuleProfile profile = decodeModules(active.encoded());
        applyModules(profile);
        if (active.needsRepair(profile.malformed()) || active.encoded().has(clickGuiSettings.id())) {
            try {
                writeModules(active, profile.malformed());
            } catch (IOException failure) {
                LOGGER.error("Could not write module config to {}", activeFile, failure);
            }
        }
    }

    private void restoreClient() {
        JsonFile client = JsonFile.readForUpdate(clientFile);
        JsonElement encodedPrefix = client.encoded().get("prefix");
        Character savedPrefix = readPrefix(encodedPrefix);
        prefix = savedPrefix == null ? DEFAULT_PREFIX : savedPrefix;
        boolean malformed = encodedPrefix != null && savedPrefix == null;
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

    private ModuleProfile decodeModules(JsonObject encoded) {
        List<ModuleState> states = new ArrayList<>();
        boolean malformed = false;
        for (Module module : modules.modules()) {
            if (module == clickGuiSettings) {
                continue;
            }
            JsonElement encodedEntry = encoded.get(module.id());
            malformed |= encodedEntry != null && !encodedEntry.isJsonObject();
            JsonObject entry = objectOrEmpty(encodedEntry);
            JsonElement encodedSettings = entry.get("settings");
            malformed |= encodedSettings != null && !encodedSettings.isJsonObject();
            JsonObject settings = objectOrEmpty(encodedSettings);
            List<Runnable> updates = new ArrayList<>();
            for (SettingGroup group : module.groups()) {
                for (Setting<?> setting : group.settings()) {
                    final SettingsJsonCodec.Decoded<Runnable> decoded =
                            SettingsJsonCodec.decode(setting, settings.get(setting.id()));
                    malformed |= decoded.malformed();
                    updates.add(decoded.value());
                }
            }
            Keybind keybind = Keybind.UNBOUND;
            boolean enabled = false;
            if (module.isToggleable()) {
                final SettingsJsonCodec.Decoded<Keybind> bind =
                        SettingsJsonCodec.decodeKeybind(entry.get("keybind"), Keybind.UNBOUND);
                malformed |= bind.malformed();
                keybind = bind.value();
                enabled = module.enabledByDefault();
                JsonElement encodedEnabled = entry.get("enabled");
                if (encodedEnabled instanceof JsonPrimitive value && value.isBoolean()) {
                    enabled = value.getAsBoolean();
                } else if (encodedEnabled != null) {
                    malformed = true;
                }
            }
            states.add(new ModuleState(module, enabled, keybind, updates));
        }

        return new ModuleProfile(states, malformed);
    }

    private List<String> applyModules(ModuleProfile profile) {
        for (ModuleState state : profile.states()) {
            state.settings().forEach(Runnable::run);
            if (state.module().isToggleable()) {
                modules.setKeybind(state.module(), state.bind());
            }
        }

        List<String> skipped = new ArrayList<>();
        for (ModuleState state : profile.states()) {
            if (!state.module().isToggleable()) {
                continue;
            }
            try {
                modules.setEnabled(state.module(), state.enabled());
            } catch (RuntimeException | Error failure) {
                LOGGER.error("Could not restore enabled state for module {}", state.module().id(), failure);
                skipped.add(state.module().name());
            }
        }
        return List.copyOf(skipped);
    }

    private JsonObject encodeModules() {
        JsonObject encoded = new JsonObject();
        for (Module module : modules.modules()) {
            if (module == clickGuiSettings) {
                continue;
            }
            JsonObject settings = new JsonObject();
            for (SettingGroup group : module.groups()) {
                for (Setting<?> setting : group.settings()) {
                    settings.add(setting.id(), SettingsJsonCodec.encode(setting));
                }
            }
            JsonObject entry = new JsonObject();
            if (module.isToggleable()) {
                entry.addProperty("enabled", module.isEnabled());
                entry.add("keybind", SettingsJsonCodec.encodeKeybind(module.keybind()));
            }
            entry.add("settings", settings);
            encoded.add(module.id(), entry);
        }
        return encoded;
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

    public void saveAfterSettingChange(Module module) {
        if (module == clickGuiSettings) {
            saveClickGuiAndLog(true);
        } else {
            saveActiveAfterChange();
        }
    }

    private void saveClickGuiAndLog(boolean reportInChat) {
        try {
            clickGui.save();
        } catch (IOException failure) {
            LOGGER.warn("Could not write ClickGUI config to {}", clickGui.path(), failure);
            if (reportInChat) {
                ChatFormatter.warning("Could not save ClickGUI settings. Retrying on the next save or on exit.");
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
        JsonFile file = JsonFile.readForUpdate(path);
        writeModules(file, decodeModules(file.encoded()).malformed());
    }

    private void writeModules(JsonFile file, boolean malformed) throws IOException {
        file.encoded().remove(clickGuiSettings.id());
        JsonFile.mergeChanges(file.encoded(), encodeModules());
        file.write(malformed);
    }

    private static Character readPrefix(JsonElement encoded) {
        if (encoded instanceof JsonPrimitive value && value.isString()) {
            String text = value.getAsString();
            if (text.length() == 1) {
                char candidate = text.charAt(0);
                if (candidate >= '!' && candidate <= '~' && candidate != '/' && !Character.isLetterOrDigit(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private static JsonObject objectOrEmpty(JsonElement encoded) {
        return encoded instanceof JsonObject object ? object : new JsonObject();
    }

    public record LoadResult(List<String> skippedTransitions, IOException activeWriteFailure) {
    }

    private record ModuleProfile(List<ModuleState> states, boolean malformed) {
    }

    private record ModuleState(Module module, boolean enabled, Keybind bind, List<Runnable> settings) {
    }
}
