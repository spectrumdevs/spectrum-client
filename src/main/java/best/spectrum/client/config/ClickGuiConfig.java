/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.impl.client.modules.ClickGUI;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

final class ClickGuiConfig {
    static final String LEGACY_HUD = "hud";
    private static final String PREFERENCES = "preferences";
    private static final String BROWSING = "browsing";
    private static final String WIDGETS_PANEL = "widgets-panel";
    private static final String ID = "[a-z0-9]+(?:-[a-z0-9]+)*";
    private static final Pattern MODULE_ID = Pattern.compile(ID);
    private static final Pattern NESTED_ID = Pattern.compile(ID + "/" + ID);

    private final Path path;
    private final List<Setting<?>> settings;
    private ClickGuiState state = ClickGuiState.DEFAULT;
    private JsonObject saved;
    private boolean hasLegacyHud;

    ClickGuiConfig(Path path, ClickGUI settings) {
        this.path = path;
        this.settings = settings.groups().stream().map(SettingGroup::settings).flatMap(List::stream).toList();
    }

    Path path() {
        return path;
    }

    ClickGuiState state() {
        return state;
    }

    void remember(ClickGuiState state) {
        this.state = Objects.requireNonNull(state);
    }

    void restore(JsonFile file, boolean removeLegacyHud) throws IOException {
        Document document = read(file.encoded());
        document.settings().forEach(Runnable::run);
        state = document.browsing();

        JsonObject snapshot = snapshot();
        hasLegacyHud = file.encoded().has(LEGACY_HUD);
        if (file.needsRepair(document.malformed()) || removeLegacyHud && hasLegacyHud) {
            write(file, snapshot, document.malformed(), removeLegacyHud);
        }
        saved = snapshot;
    }

    void save(boolean removeLegacyHud) throws IOException {
        JsonObject snapshot = snapshot();
        if (snapshot.equals(saved) && !(removeLegacyHud && hasLegacyHud)) {
            return;
        }
        final JsonFile file = JsonFile.readForUpdate(path);
        write(file, snapshot, read(file.encoded()).malformed(), removeLegacyHud);
        saved = snapshot;
    }

    private void write(JsonFile file, JsonObject snapshot, boolean malformed, boolean removeLegacyHud)
            throws IOException {
        for (String section : List.of(PREFERENCES, BROWSING)) {
            JsonObject target = file.encoded().get(section) instanceof JsonObject existing ? existing : new JsonObject();
            snapshot.getAsJsonObject(section).entrySet().forEach(entry -> target.add(entry.getKey(), entry.getValue()));
            file.encoded().add(section, target);
        }
        if (removeLegacyHud) {
            file.encoded().remove(LEGACY_HUD);
        }
        file.write(malformed);
        hasLegacyHud = file.encoded().has(LEGACY_HUD);
    }

    private JsonObject snapshot() {
        final JsonObject preferences = new JsonObject();
        for (Setting<?> setting : settings) {
            preferences.add(setting.id(), SettingsJsonCodec.encode(setting));
        }
        final JsonObject snapshot = new JsonObject();
        snapshot.add(PREFERENCES, preferences);
        snapshot.add(BROWSING, encodeBrowsing(state));
        return snapshot;
    }

    private Document read(JsonObject encoded) {
        final StateReader reader = new StateReader();
        JsonObject preferences = reader.object(encoded.get(PREFERENCES));
        List<Runnable> updates = new ArrayList<>();
        for (Setting<?> setting : settings) {
            final SettingsJsonCodec.Decoded<Runnable> decoded =
                    SettingsJsonCodec.decode(setting, preferences.get(setting.id()));
            reader.malformed |= decoded.malformed();
            updates.add(decoded.value());
        }
        ClickGuiState browsing = reader.browsing(reader.object(encoded.get(BROWSING)));
        return new Document(updates, browsing, reader.malformed);
    }

    private static JsonObject encodeBrowsing(ClickGuiState state) {
        final JsonObject encoded = new JsonObject();
        final JsonObject panels = new JsonObject();
        for (ModuleCategory category : ModuleCategory.values()) {
            ClickGuiState.Panel panel = state.panels().get(category);
            if (panel != null) {
                panels.add(categoryId(category), encodePanel(panel));
            }
        }
        encoded.add("panels", panels);
        final JsonArray stack = new JsonArray();
        state.stack().forEach(category -> stack.add(categoryId(category)));
        encoded.add("stack", stack);
        encoded.add("expanded-modules", encodeIds(state.expandedModules()));
        encoded.add("folded-groups", encodeIds(state.foldedGroups()));
        encoded.add("expanded-editors", encodeIds(state.expandedEditors()));

        final JsonObject choices = new JsonObject();
        state.choices().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            final JsonObject choice = new JsonObject();
            choice.addProperty("filter", entry.getValue().filter());
            choice.addProperty("scroll", entry.getValue().scroll());
            choices.add(entry.getKey(), choice);
        });
        encoded.add("choices", choices);
        encoded.addProperty("horizontal-scroll", state.horizontalScroll());
        encoded.addProperty("search-open", state.searchOpen());
        encoded.addProperty("query", state.query());
        encoded.add(WIDGETS_PANEL, encodePanel(state.widgetsPanel()));
        return encoded;
    }

    private static JsonObject encodePanel(ClickGuiState.Panel panel) {
        final JsonObject encoded = new JsonObject();
        encoded.add("position", encodePosition(panel.position()));
        encoded.addProperty("folded", panel.folded());
        encoded.addProperty("scroll", panel.scroll());
        encoded.addProperty("unfiltered-scroll", panel.unfilteredScroll());
        return encoded;
    }

    private static JsonElement encodePosition(ClickGuiState.Position position) {
        if (position == null) {
            return JsonNull.INSTANCE;
        }
        final JsonObject encoded = new JsonObject();
        encoded.addProperty("x", position.x());
        encoded.addProperty("y", position.y());
        return encoded;
    }

    private static JsonArray encodeIds(Set<String> ids) {
        final JsonArray encoded = new JsonArray();
        ids.stream().sorted().forEach(encoded::add);
        return encoded;
    }

    private static String categoryId(ModuleCategory category) {
        return category.name().toLowerCase(Locale.ROOT);
    }

    private static ModuleCategory category(String id) {
        for (ModuleCategory category : ModuleCategory.values()) {
            if (categoryId(category).equals(id)) {
                return category;
            }
        }
        return null;
    }

    private static String id(String value, Pattern pattern) {
        return pattern.matcher(value).matches() ? value : null;
    }

    private record Document(List<Runnable> settings, ClickGuiState browsing, boolean malformed) {
    }

    private static final class StateReader {
        private boolean malformed;

        private ClickGuiState browsing(JsonObject data) {
            final EnumMap<ModuleCategory, ClickGuiState.Panel> panels = new EnumMap<>(ModuleCategory.class);
            for (final Map.Entry<String, JsonElement> entry : object(data.get("panels")).entrySet()) {
                ModuleCategory category = category(entry.getKey());
                if (category == null || !(entry.getValue() instanceof JsonObject panel)) {
                    malformed = true;
                    continue;
                }
                panels.put(category, panel(panel));
            }

            final HashMap<String, ClickGuiState.ChoiceList> choices = new HashMap<>();
            for (final Map.Entry<String, JsonElement> entry : object(data.get("choices")).entrySet()) {
                if (id(entry.getKey(), NESTED_ID) == null || !(entry.getValue() instanceof JsonObject choice)) {
                    malformed = true;
                    continue;
                }
                choices.put(entry.getKey(), new ClickGuiState.ChoiceList(text(choice.get("filter")),
                        scroll(choice.get("scroll"))));
            }

            return new ClickGuiState(panels, List.copyOf(readIds(data.get("stack"), ClickGuiConfig::category)),
                    readIds(data.get("expanded-modules"), value -> id(value, MODULE_ID)),
                    readIds(data.get("folded-groups"), value -> id(value, NESTED_ID)),
                    readIds(data.get("expanded-editors"), value -> id(value, NESTED_ID)),
                    choices, scroll(data.get("horizontal-scroll")), bool(data.get("search-open")),
                    text(data.get("query")), panel(object(data.get(WIDGETS_PANEL))));
        }

        private ClickGuiState.Panel panel(JsonObject data) {
            return new ClickGuiState.Panel(position(data.get("position")), bool(data.get("folded")),
                    scroll(data.get("scroll")), scroll(data.get("unfiltered-scroll")));
        }

        private ClickGuiState.Position position(JsonElement value) {
            if (value == null || value.isJsonNull()) {
                return null;
            }
            if (value instanceof JsonObject coordinates) {
                double x = coordinate(coordinates.get("x"), -ClickGuiState.MAX_COORDINATE, Double.NaN);
                double y = coordinate(coordinates.get("y"), -ClickGuiState.MAX_COORDINATE, Double.NaN);
                if (Double.isFinite(x) && Double.isFinite(y)) {
                    return new ClickGuiState.Position(x, y);
                }
            }
            malformed = true;
            return null;
        }

        private <T> Set<T> readIds(JsonElement value, Function<String, T> parser) {
            final LinkedHashSet<T> ids = new LinkedHashSet<>();
            if (value instanceof JsonArray values) {
                for (JsonElement element : values) {
                    T decoded = parser.apply(text(element));
                    if (decoded == null || !ids.add(decoded)) {
                        malformed = true;
                    }
                }
            } else {
                malformed |= value != null;
            }
            return ids;
        }

        private JsonObject object(JsonElement value) {
            if (value instanceof JsonObject object) {
                return object;
            }
            malformed |= value != null;
            return new JsonObject();
        }

        private boolean bool(JsonElement value) {
            if (value instanceof JsonPrimitive primitive && primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            malformed |= value != null;
            return false;
        }

        private String text(JsonElement value) {
            if (value instanceof JsonPrimitive primitive && primitive.isString()) {
                return primitive.getAsString();
            }
            malformed |= value != null;
            return "";
        }

        private double scroll(JsonElement value) {
            return coordinate(value, 0, 0);
        }

        private double coordinate(JsonElement value, double minimum, double fallback) {
            if (value instanceof JsonPrimitive primitive && primitive.isNumber()) {
                double number = primitive.getAsDouble();
                if (Double.isFinite(number) && number >= minimum && number <= ClickGuiState.MAX_COORDINATE) {
                    return number;
                }
            }
            malformed |= value != null;
            return fallback;
        }
    }
}
