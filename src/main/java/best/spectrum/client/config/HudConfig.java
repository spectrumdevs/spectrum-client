/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.config;

import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.hud.HudLayout;
import best.spectrum.client.ui.hud.HudLayout.Flow;
import best.spectrum.client.ui.hud.HudLayout.Placement;
import best.spectrum.client.ui.hud.HudLayout.Region;
import best.spectrum.client.ui.hud.HudWidget;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

final class HudConfig {
    private static final Pattern WIDGET_ID = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final Path path;
    private final HudLayout layout;
    private final List<Setting<?>> settings;
    private List<String> storedOrder = List.of();
    private JsonObject saved;

    HudConfig(Path path, HUD module) {
        this.path = path;
        layout = module.layout();
        settings = module.groups().stream().map(SettingGroup::settings).flatMap(List::stream).toList();
    }

    Path path() {
        return path;
    }

    boolean isPersisted() {
        return saved != null;
    }

    void restore(JsonElement legacyLayout, JsonElement legacySettings) throws IOException {
        final JsonFile file = JsonFile.readForUpdate(path);
        if (file.isMissing()) {
            if (legacyLayout instanceof JsonObject data) {
                JsonFile.mergeChanges(file.encoded(), data.deepCopy());
            }
            if (legacySettings != null) {
                file.encoded().add("settings", legacySettings.deepCopy());
            }
        }

        final Document document = read(file.encoded());
        document.updates().forEach(Runnable::run);
        final JsonObject snapshot = snapshot();
        if (file.needsRepair(document.malformed()) || file.encoded().has("flows")) {
            write(file, snapshot, !file.isMissing() && document.malformed());
        }
        saved = snapshot;
    }

    void save() throws IOException {
        final JsonObject snapshot = snapshot();
        if (snapshot.equals(saved)) return;

        final JsonFile file = JsonFile.readForUpdate(path);
        write(file, snapshot, read(file.encoded()).malformed());
        saved = snapshot;
    }

    private static void write(JsonFile file, JsonObject snapshot, boolean malformed) throws IOException {
        file.encoded().remove("flows");
        JsonFile.mergeChanges(file.encoded(), snapshot);
        file.write(malformed);
    }

    private JsonObject snapshot() {
        final JsonObject data = new JsonObject();
        final JsonObject values = new JsonObject();
        for (final Setting<?> setting : settings) {
            values.add(setting.id(), SettingsJsonCodec.encode(setting));
        }
        data.add("settings", values);

        final JsonArray order = new JsonArray();
        final List<String> ids = new ArrayList<>(layout.order());
        // mergeChanges preserves absent widgets' objects, but replaces arrays wholesale.
        for (int i = 0; i < storedOrder.size(); i++) {
            final String id = storedOrder.get(i);
            if (!ids.contains(id)) {
                ids.add(Math.min(i, ids.size()), id);
            }
        }
        ids.forEach(order::add);
        data.add("order", order);

        final JsonObject widgets = new JsonObject();
        for (final HudWidget widget : layout.widgets()) {
            final Placement placement = widget.placement();
            final JsonObject entry = new JsonObject();
            entry.addProperty("visible", placement.visible());
            entry.addProperty("region", placement.region().name());
            entry.addProperty("flow", placement.flow().name());
            entry.addProperty("x", placement.x());
            entry.addProperty("y", placement.y());
            for (final Setting<?> setting : widget.settings()) {
                entry.add(setting.id(), SettingsJsonCodec.encode(setting));
            }
            widgets.add(widget.id(), entry);
        }
        data.add("widgets", widgets);

        return data;
    }

    private Document read(JsonObject data) {
        final StateReader reader = new StateReader();
        final List<Runnable> updates = new ArrayList<>();
        final JsonObject values = reader.object(data.get("settings"));
        for (final Setting<?> setting : settings) {
            final SettingsJsonCodec.Decoded<Runnable> decoded =
                    SettingsJsonCodec.decode(setting, values.get(setting.id()));
            reader.malformed |= decoded.malformed();
            updates.add(decoded.value());
        }

        final List<String> order = reader.order(data.get("order"));
        updates.add(() -> {
            storedOrder = order;
            layout.restoreOrder(order);
        });

        final EnumMap<Region, LegacyFlow> legacy = new EnumMap<>(Region.class);
        final JsonObject flows = reader.object(data.get("flows"));
        for (final Region region : Region.values()) {
            if (region == Region.FREE || !flows.has(region.name())) continue;
            final LegacyFlow flow = reader.enumValue(flows.get(region.name()), LegacyFlow.class);
            if (flow != null) {
                legacy.put(region, flow);
            }
        }

        final JsonObject widgets = reader.object(data.get("widgets"));
        for (final HudWidget widget : layout.widgets()) {
            if (!widgets.has(widget.id())) continue;

            final JsonObject entry = reader.object(widgets.get(widget.id()));
            final Placement placement = reader.placement(entry);
            if (placement != null) {
                if (entry.has("flow")) {
                    legacy.remove(placement.region());
                }
                updates.add(() -> widget.place(placement));
            }
            for (final Setting<?> setting : widget.settings()) {
                final SettingsJsonCodec.Decoded<Runnable> decoded =
                        SettingsJsonCodec.decode(setting, entry.get(setting.id()));
                reader.malformed |= decoded.malformed();
                updates.add(decoded.value());
            }
        }

        legacy.forEach((region, flow) -> updates.add(() -> migrateFlow(region, flow)));
        return new Document(updates, reader.malformed);
    }

    private enum LegacyFlow {
        RIGHT, DOWN, LEFT, UP
    }

    private void migrateFlow(Region region, LegacyFlow direction) {
        final boolean row = direction == LegacyFlow.RIGHT || direction == LegacyFlow.LEFT;
        final List<String> order = new ArrayList<>(layout.order());
        final List<Integer> indices = new ArrayList<>();
        for (final HudWidget widget : layout.widgets()) {
            final Placement placement = widget.placement();
            if (placement.region() != region) continue;
            widget.place(placement.withFlow(row ? Flow.ROW : Flow.COLUMN));
            indices.add(order.indexOf(widget.id()));
        }

        // The old layout visited outward-facing corners in reverse, including hidden tiles.
        final boolean reverse = row ? region.right == (direction == LegacyFlow.RIGHT)
                : region.bottom == (direction == LegacyFlow.DOWN);
        if (!reverse || indices.size() < 2) return;
        Collections.sort(indices);
        for (int i = 0; i < indices.size() / 2; i++) {
            Collections.swap(order, indices.get(i), indices.get(indices.size() - 1 - i));
        }
        layout.restoreOrder(order);
    }

    private record Document(List<Runnable> updates, boolean malformed) {
    }

    private static final class StateReader {
        private boolean malformed;

        private List<String> order(JsonElement value) {
            if (value instanceof JsonArray values) {
                final Set<String> ids = new LinkedHashSet<>();
                for (final JsonElement element : values) {
                    if (!(element instanceof JsonPrimitive id) || !id.isString()
                            || !WIDGET_ID.matcher(id.getAsString()).matches() || !ids.add(id.getAsString())) {
                        malformed = true;
                    }
                }
                return List.copyOf(ids);
            }
            malformed |= value != null;
            return List.of();
        }

        private Placement placement(JsonObject data) {
            final Region region = enumValue(data.get("region"), Region.class);
            final Flow flow = data.has("flow") ? enumValue(data.get("flow"), Flow.class) : Flow.COLUMN;
            final double x = coordinate(data.get("x"));
            final double y = coordinate(data.get("y"));
            final Boolean visible = bool(data.get("visible"));
            if (region != null && visible != null && Double.isFinite(x) && Double.isFinite(y)) {
                return new Placement(visible, region, flow == null ? Flow.COLUMN : flow, (float) x, (float) y);
            }
            malformed = true;
            return null;
        }

        private JsonObject object(JsonElement value) {
            if (value instanceof JsonObject object) {
                return object;
            }
            malformed |= value != null;
            return new JsonObject();
        }

        private <T extends Enum<T>> T enumValue(JsonElement value, Class<T> type) {
            if (value instanceof JsonPrimitive primitive && primitive.isString()) {
                for (final T candidate : type.getEnumConstants()) {
                    if (candidate.name().equals(primitive.getAsString())) return candidate;
                }
            }
            malformed = true;
            return null;
        }

        private Boolean bool(JsonElement value) {
            if (value instanceof JsonPrimitive primitive && primitive.isBoolean()) {
                return primitive.getAsBoolean();
            }
            malformed |= value != null;
            return null;
        }

        private double coordinate(JsonElement value) {
            if (value == null) return 0;

            if (value instanceof JsonPrimitive primitive && primitive.isNumber()) {
                final double number = primitive.getAsDouble();
                if (number >= 0 && number <= 1) {
                    return number;
                }
            }
            malformed = true;
            return Double.NaN;
        }
    }
}
