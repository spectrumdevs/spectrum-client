/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.component;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.setting.EnumMultiSelectSetting;
import best.spectrum.client.module.setting.EnumSetting;
import best.spectrum.client.module.setting.RegistryMultiSelectSetting;
import best.spectrum.client.module.setting.RegistrySetting;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import static com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_END;
import static com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_HOME;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER;
import static com.mojang.blaze3d.platform.InputConstants.KEY_PAGEDOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_PAGEUP;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RETURN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_SPACE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
import static com.mojang.blaze3d.platform.InputConstants.KEY_UP;
import static com.mojang.blaze3d.platform.InputConstants.MOD_ALT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
import static com.mojang.blaze3d.platform.InputConstants.MOD_SUPER;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;

public final class Dropdown<T> extends SettingControl {
    private static final int MAX_ROWS = 5;
    private static final int OPTION_HIGHLIGHT = 0x991d4674;
    private static final int DISABLED = 0x99c6e7ff;
    private static final float MAX_TRIGGER_WIDTH = 86;

    private final Setting<T> single;
    private final Setting<Set<T>> multiple;
    private final List<T> choices;
    private final Registry<T> registry;
    private final TextBuffer filter = new TextBuffer();

    private List<Option<T>> options;
    private List<Option<T>> matches = List.of();
    private String needle;
    private boolean expanded;
    private float reveal;
    private int firstRow;
    private double scrollRemainder;
    private Focus focus = Focus.TRIGGER;
    private int activeRow;
    private boolean draggingRail;
    private float railGrab;

    private float rowHeight = ROW_HEIGHT;
    private float optionHeight = 19;
    private float clearHeight = 18;
    private float topMargin = 2;
    private float bottomMargin = 4;
    private float gap = 3;
    private float inset = 4;
    private float railWidth = 6;
    private float triggerWidth = 57;
    private float arrowInset = 6;
    private float arrowSlot = 6;
    private float textWidth = -1;
    private float clearWidth = 39;
    private String summary = "Select";
    private T summaryValue;

    private Dropdown(Setting<T> single, Setting<Set<T>> multiple, List<T> choices, Registry<T> registry,
            ClickGuiState.ChoiceList state, boolean expanded) {
        super(single != null ? single : multiple);
        this.single = single;
        this.multiple = multiple;
        this.choices = choices;
        this.registry = registry;
        this.expanded = expanded;
        reveal = expanded ? 1 : 0;
        if (state != null) {
            filter.set(registry == null ? "" : state.filter());
            firstRow = (int) Math.round(state.scroll());
        }
    }

    public static Dropdown<?> create(Setting<?> setting, ClickGuiState.ChoiceList state, boolean expanded) {
        return switch (setting) {
            case EnumSetting<?> value -> forEnum(value, state, expanded);
            case EnumMultiSelectSetting<?> value -> forEnumSet(value, state, expanded);
            case RegistrySetting<?> value -> forRegistry(value, state, expanded);
            case RegistryMultiSelectSetting<?> value -> forRegistrySet(value, state, expanded);
            default -> throw new IllegalArgumentException("Expected a choice setting: " + setting.id());
        };
    }

    private static <E extends Enum<E>> Dropdown<E> forEnum(EnumSetting<E> setting,
            ClickGuiState.ChoiceList state, boolean expanded) {
        return new Dropdown<>(setting, null, setting.choices(), null, state, expanded);
    }

    private static <E extends Enum<E>> Dropdown<E> forEnumSet(EnumMultiSelectSetting<E> setting,
            ClickGuiState.ChoiceList state, boolean expanded) {
        return new Dropdown<>(null, setting, setting.choices(), null, state, expanded);
    }

    private static <T> Dropdown<T> forRegistry(RegistrySetting<T> setting,
            ClickGuiState.ChoiceList state, boolean expanded) {
        return new Dropdown<>(setting, null, setting.choices(), setting.registry(), state, expanded);
    }

    private static <T> Dropdown<T> forRegistrySet(RegistryMultiSelectSetting<T> setting,
            ClickGuiState.ChoiceList state, boolean expanded) {
        return new Dropdown<>(null, setting, setting.choices(), setting.registry(), state, expanded);
    }

    @Override
    public ClickGuiState.ChoiceList choiceList() {
        return new ClickGuiState.ChoiceList(filter.value(), firstRow);
    }

    @Override
    public boolean expanded() {
        return expanded;
    }

    @Override
    public void sample(Context context) {
        if (expanded) {
            loadOptions();
        }
        reveal = context.animations().animate(this, expanded, Motion.REVEAL);
        rowHeight = context.snap(ROW_HEIGHT);
        optionHeight = context.snap(CONTROL_HEIGHT);
        clearHeight = context.snap(18);
        topMargin = context.snap(2);
        bottomMargin = context.snap(4);
        gap = context.snap(3);
        inset = context.snap(4);
        railWidth = context.snap(6);
        arrowInset = context.snap(6);
        arrowSlot = context.snap(6);
        if (single != null && !Objects.equals(summaryValue, single.get())) {
            summaryValue = single.get();
            summary = displayName(summaryValue, id(summaryValue));
            textWidth = -1;
        }
        if (textWidth < 0) {
            textWidth = FontRenderer.width(summary, TEXT_SIZE, Weight.REGULAR);
        }
        float pixel = context.pixel();
        float triggerPadding = gap + triggerTrailingSpace();
        triggerWidth = Math.min(context.snap(MAX_TRIGGER_WIDTH), captionBoxWidth(textWidth, triggerPadding, pixel));
        if (multiple != null) {
            float clearAdvance = FontRenderer.width("Clear", TEXT_SIZE, Weight.REGULAR);
            clearWidth = captionBoxWidth(clearAdvance, 2 * gap, pixel);
        }
    }

    @Override
    public float height() {
        return rowHeight + reveal * (topMargin + panelHeight() + bottomMargin);
    }

    @Override
    public float focusY() {
        return switch (focus) {
            case TRIGGER -> y + rowHeight / 2;
            case FILTER -> panelY() + inset + optionHeight / 2;
            case OPTION -> listY() + (activeRow - firstRow + 0.5f) * optionHeight;
            case CLEAR -> clearY() + clearHeight / 2;
        };
    }

    @Override
    public void focusEntered(Context context, boolean backward) {
        Focus next = backward && expanded ? lastFocus() : Focus.TRIGGER;
        if (next == Focus.OPTION) {
            focusOptions();
        } else {
            moveFocus(next);
        }
    }

    @Override
    public ImeBounds imeBounds() {
        if (focus != Focus.FILTER) {
            return null;
        }
        positionFilter();
        return filter.imeBounds();
    }

    @Override
    @SuppressWarnings("try")
    public void draw(GuiCanvas paint, Context context, float mouseX, float mouseY) {
        boolean focused = context.focused(this);
        float buttonX = triggerX();
        float buttonY = paint.snap(y + (rowHeight - optionHeight) / 2);
        drawLabel(paint, Math.max(0, width - triggerWidth - arrowInset));
        boolean highlight = (focused && focus == Focus.TRIGGER) || hitTrigger(mouseX, mouseY);
        frame(paint, buttonX, buttonY, triggerWidth, optionHeight, highlight);
        text(paint, summary, buttonX + gap, buttonY, triggerCaptionWidth(), optionHeight, TEXT);
        drawArrow(paint, buttonX + triggerWidth - arrowInset - arrowSlot / 2, buttonY + optionHeight / 2);
        if (reveal <= 0) {
            return;
        }

        float panelY = panelY();
        float visibleHeight = Math.min(panelHeight(), paint.snap(y + height()) - panelY);
        if (visibleHeight <= 0) {
            return;
        }
        try (final GuiCanvas.Clip ignored = paint.clip(x, panelY, width, visibleHeight)) {
            frame(paint, x, panelY, width, panelHeight(), false);
            if (registry != null) {
                boolean hovered = expanded && mouseY < panelY + visibleHeight && hitFilter(mouseX, mouseY);
                drawFilter(paint, focused && focus == Focus.FILTER, hovered);
            }
            drawOptions(paint, focused, mouseX, mouseY, panelY + visibleHeight);
            if (multiple != null && clearY() < panelY + visibleHeight) {
                boolean enabled = !multiple.get().isEmpty();
                boolean hovered = expanded && mouseY < panelY + visibleHeight && hitClear(mouseX, mouseY);
                if (enabled && (hovered || (focused && focus == Focus.CLEAR))) {
                    frame(paint, clearX(), clearY(), clearWidth, clearHeight, true);
                }
                text(paint, "Clear", clearX() + gap, clearY(), clearCaptionWidth(),
                        clearHeight, enabled ? ACCENT : DISABLED);
            }
        }
    }

    private void drawArrow(GuiCanvas paint, float x, float y) {
        double angle = reveal * Math.PI / 2;
        float cosine = (float) Math.cos(angle);
        float sine = (float) Math.sin(angle);
        float tipX = x + 1.5f * cosine;
        float tipY = y + 1.5f * sine;
        paint.line(x - cosine + 2.5f * sine, y - sine - 2.5f * cosine, tipX, tipY, LINE, ACCENT);
        paint.line(x - cosine - 2.5f * sine, y - sine + 2.5f * cosine, tipX, tipY, LINE, ACCENT);
    }

    private void drawFilter(GuiCanvas paint, boolean focused, boolean hovered) {
        float filterX = x + inset;
        float filterY = panelY() + inset;
        frame(paint, filterX, filterY, innerWidth(), optionHeight, focused || hovered);
        if (filter.value().isEmpty() && !filter.composing()) {
            String placeholder = switch (registry.key().identifier().getPath()) {
                case "block" -> "Filter blocks";
                case "item" -> "Filter items";
                default -> "Filter";
            };
            text(paint, placeholder, filterX + inset, filterY, innerWidth() - 2 * inset, optionHeight, MUTED);
        }
        filter.draw(paint, filterX + inset, filterY, innerWidth() - 2 * inset, optionHeight, TEXT, focused);
    }

    private void drawOptions(GuiCanvas paint, boolean focused, float mouseX, float mouseY, float bottom) {
        float listX = x + inset;
        float listY = listY();
        float contentWidth = innerWidth();
        if (listY >= bottom) {
            return;
        }
        if (matches.isEmpty()) {
            text(paint, "No matches", listX + inset, listY, contentWidth - 2 * inset, optionHeight, MUTED);
            return;
        }
        if (maxFirstRow() > 0) {
            contentWidth -= railWidth;
            paint.rect(listX + contentWidth, listY, railWidth, listHeight(), CONTROL);
            float thumbTop = paint.snap(thumbY());
            float thumbBottom = paint.snap(thumbY() + thumbHeight());
            paint.rect(listX + contentWidth + paint.pixel(), thumbTop, railWidth - 2 * paint.pixel(),
                    thumbBottom - thumbTop, BORDER);
        }
        for (int i = firstRow; i < firstRow + visibleRows(); i++) {
            float rowY = listY + (i - firstRow) * optionHeight;
            if (rowY >= bottom) {
                break;
            }
            Option<T> option = matches.get(i);
            boolean checked = isSelected(option.value());
            boolean highlighted = expanded && mouseY < bottom
                    && hit(mouseX, mouseY, listX, rowY, contentWidth, optionHeight);
            boolean active = focused && focus == Focus.OPTION && i == activeRow;
            if (highlighted || active || checked) {
                paint.rect(listX, rowY, contentWidth, optionHeight, OPTION_HIGHLIGHT);
            }
            float boxX = listX + inset;
            checkbox(paint, boxX, paint.snap(rowY + (optionHeight - paint.snap(12)) / 2),
                    checked, highlighted, active);
            float nameX = boxX + paint.snap(12) + paint.snap(6);
            text(paint, option.name(), nameX, rowY, listX + contentWidth - nameX - inset, optionHeight, TEXT);
        }
    }

    private static void frame(GuiCanvas paint, float x, float y, float width, float height, boolean active) {
        paint.rect(x, y, width, height, CONTROL);
        paint.outline(x, y, width, height, 0, Math.max(paint.pixel(), paint.snap(LINE)), active ? FOCUS : BORDER);
    }

    @SuppressWarnings("try")
    private static void text(GuiCanvas paint, String label, float x, float y, float width, float height, int color) {
        if (width <= 0) {
            return;
        }
        try (final GuiCanvas.Clip ignored = paint.clip(x, y, width, height)) {
            paint.text(fit(label, width), x, y + FontRenderer.baseline(TEXT_SIZE, Weight.REGULAR, height),
                    TEXT_SIZE, Weight.REGULAR, color);
        }
    }

    private static String fit(String label, float width) {
        if (FontRenderer.width(label, TEXT_SIZE, Weight.REGULAR) <= width + 0.01f) {
            return label;
        }
        float remaining = width - FontRenderer.width("…", TEXT_SIZE, Weight.REGULAR);
        if (remaining <= 0) {
            return "";
        }
        int end = 0;
        while (end < label.length()) {
            int next = label.offsetByCodePoints(end, 1);
            remaining -= FontRenderer.width(label.substring(end, next), TEXT_SIZE, Weight.REGULAR);
            if (remaining < 0) {
                break;
            }
            end = next;
        }
        return label.substring(0, end) + "…";
    }

    @Override
    public boolean mousePressed(Context context, float x, float y, int button, int modifiers) {
        if (button != MOUSE_BUTTON_LEFT) {
            return false;
        }
        if (hitTrigger(x, y)) {
            context.focus(this);
            toggle();
            return true;
        }
        if (!expanded || y >= this.y + height()) {
            return false;
        }
        if (registry != null && hitFilter(x, y)) {
            context.focus(this);
            moveFocus(Focus.FILTER);
            positionFilter();
            filter.placeCaret(x, (modifiers & MOD_SHIFT) != 0);
            return true;
        }
        if (hitList(x, y) && !matches.isEmpty()) {
            if (maxFirstRow() > 0 && x >= this.x + width - inset - railWidth) {
                draggingRail = true;
                railGrab = y >= thumbY() && y < thumbY() + thumbHeight() ? y - thumbY() : thumbHeight() / 2;
                dragRail(y);
                context.capture(this);
                return true;
            }
            context.focus(this);
            moveFocus(Focus.OPTION);
            activeRow = firstRow + (int) ((y - listY()) / optionHeight);
            choose(context, activeRow, true);
            return true;
        }
        if (multiple != null && !multiple.get().isEmpty() && hitClear(x, y)) {
            context.focus(this);
            clear(context);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(Context context, float x, float y, int button, int modifiers) {
        if (!draggingRail || button != MOUSE_BUTTON_LEFT) {
            return false;
        }
        dragRail(y);
        return true;
    }

    @Override
    public boolean mouseReleased(Context context, float x, float y, int button, int modifiers) {
        if (!draggingRail || button != MOUSE_BUTTON_LEFT) {
            return false;
        }
        draggingRail = false;
        context.releaseCapture(this);
        return true;
    }

    @Override
    public boolean mouseScrolled(Context context, float x, float y, double amount) {
        if (!expanded || !Double.isFinite(amount) || maxFirstRow() == 0 || !hitList(x, y)
                || y >= this.y + height()) {
            return false;
        }
        scrollRemainder -= amount;
        int rows = (int) scrollRemainder;
        scrollRemainder -= rows;
        scrollTo((int) Math.clamp((long) firstRow + rows, 0, maxFirstRow()));
        return true;
    }

    @Override
    public boolean keyPressed(Context context, int key, int modifiers, boolean repeat) {
        int shortcuts = modifiers & (MOD_CONTROL | MOD_ALT | MOD_SUPER | MOD_SHIFT);
        boolean activate = key == KEY_RETURN || key == KEY_NUMPADENTER || key == KEY_SPACE;
        if (focus == Focus.FILTER && filter.composing()) {
            return key == KEY_ESCAPE || key == KEY_TAB || activate
                    || filter.keyPressed(context, key, modifiers);
        }
        if (key == KEY_ESCAPE && expanded) {
            toggle();
            return true;
        }
        if (key == KEY_TAB && expanded) {
            return traverse((modifiers & MOD_SHIFT) != 0);
        }
        if (focus == Focus.FILTER) {
            if (key == KEY_DOWN && shortcuts == 0 && !matches.isEmpty()) {
                focusOptions();
                return true;
            }
            boolean handled = filter.keyPressed(context, key, modifiers);
            if (handled) {
                filterChanged();
            }
            return handled;
        }
        if (activate) {
            if (!repeat) {
                switch (focus) {
                    case TRIGGER -> toggle();
                    case OPTION -> choose(context, activeRow, true);
                    case CLEAR -> clear(context);
                    case FILTER -> { }
                }
            }
            return true;
        }
        if (shortcuts != 0) {
            return false;
        }
        if (focus == Focus.OPTION && isNavigation(key)) {
            navigate(key);
            return true;
        }
        if (focus == Focus.TRIGGER && isNavigation(key)) {
            if (!expanded && single != null && registry == null) {
                loadOptions();
                choose(context, nextRow(key, preferredRow()), false);
                return true;
            }
            if (expanded) {
                return traverse(false);
            }
        }
        return false;
    }

    @Override
    public boolean charTyped(Context context, String input) {
        if (focus == Focus.FILTER) {
            if (filter.charTyped(input)) {
                filterChanged();
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean preedit(Context context, String text, int cursor, int selectionLength) {
        return focus == Focus.FILTER && filter.preedit(text, cursor, selectionLength);
    }

    @Override
    public void blur(Context context) {
        moveFocus(Focus.TRIGGER);
    }

    @Override
    public void cancel(Context context) {
        blur(context);
        draggingRail = false;
        context.releaseCapture(this);
    }

    private void loadOptions() {
        if (options == null) {
            options = choices.stream().map(value -> {
                String id = id(value);
                String name = displayName(value, id);
                return new Option<>(value, name, name.toLowerCase(Locale.ROOT), id.toLowerCase(Locale.ROOT));
            }).toList();
            filterChanged();
            firstRow = Math.clamp(firstRow, 0, maxFirstRow());
        }
    }

    private void filterChanged() {
        String query = filter.value().strip().toLowerCase(Locale.ROOT);
        if (Objects.equals(query, needle)) {
            return;
        }
        if (needle != null) {
            firstRow = 0;
            activeRow = 0;
            scrollRemainder = 0;
        }
        needle = query;
        matches = query.isEmpty() ? options : options.stream()
                .filter(option -> option.searchName().contains(query) || option.searchId().contains(query)).toList();
    }

    private String id(T value) {
        return registry == null ? ((Enum<?>) value).name() : Objects.toString(registry.getKey(value), "");
    }

    private String displayName(T value, String id) {
        if (registry == null) {
            final String label = value.toString();
            return label.equals(id) ? humanize(id.toLowerCase(Locale.ROOT)) : label;
        }
        return switch (value) {
            case Block block -> block.getName().getString();
            // Item stacks need components that Minecraft may not bind until a world loads.
            case Item item -> Component.translatableWithFallback(item.getDescriptionId(),
                    humanize(id.substring(id.indexOf(':') + 1))).getString();
            default -> humanize(id.substring(id.indexOf(':') + 1));
        };
    }

    private static String humanize(String text) {
        StringBuilder result = new StringBuilder(text.length());
        boolean initial = true;
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '_' || character == '-') {
                result.append(' ');
                initial = true;
            } else {
                result.append(initial ? Character.toUpperCase(character) : character);
                initial = false;
            }
        }
        return result.toString();
    }

    private void choose(Context context, int index, boolean close) {
        if (index < 0 || index >= matches.size()) {
            return;
        }
        T value = matches.get(index).value();
        if (single != null) {
            if (!Objects.equals(single.get(), value)) {
                try {
                    single.set(value);
                } catch (IllegalArgumentException ignored) {
                    return;
                }
                context.commit();
            }
            if (close) {
                toggle();
            }
            return;
        }
        Set<T> selection = new HashSet<>(multiple.get());
        if (!selection.remove(value)) {
            selection.add(value);
        }
        try {
            multiple.set(selection);
        } catch (IllegalArgumentException ignored) {
            return;
        }
        context.commit();
    }

    private void clear(Context context) {
        if (multiple.get().isEmpty()) {
            return;
        }
        try {
            multiple.set(Set.of());
        } catch (IllegalArgumentException ignored) {
            return;
        }
        context.commit();
        if (registry != null) {
            moveFocus(Focus.FILTER);
        } else {
            focusOptions();
        }
    }

    private boolean isSelected(T value) {
        return single != null ? Objects.equals(value, single.get()) : multiple.get().contains(value);
    }

    private boolean traverse(boolean backward) {
        Focus next = backward ? switch (focus) {
            case TRIGGER -> null;
            case FILTER -> Focus.TRIGGER;
            case OPTION -> registry != null ? Focus.FILTER : Focus.TRIGGER;
            case CLEAR -> !matches.isEmpty() ? Focus.OPTION : registry != null ? Focus.FILTER : Focus.TRIGGER;
        } : switch (focus) {
            case TRIGGER -> registry != null ? Focus.FILTER : !matches.isEmpty() ? Focus.OPTION : clearFocusTarget();
            case FILTER -> !matches.isEmpty() ? Focus.OPTION : clearFocusTarget();
            case OPTION -> clearFocusTarget();
            case CLEAR -> null;
        };
        if (next == null) {
            return false;
        }
        if (next == Focus.OPTION) {
            focusOptions();
        } else {
            moveFocus(next);
        }
        return true;
    }

    private Focus lastFocus() {
        if (clearFocusTarget() != null) {
            return Focus.CLEAR;
        }
        return !matches.isEmpty() ? Focus.OPTION : registry != null ? Focus.FILTER : Focus.TRIGGER;
    }

    private Focus clearFocusTarget() {
        return multiple != null && !multiple.get().isEmpty() ? Focus.CLEAR : null;
    }

    private void toggle() {
        expanded = !expanded;
        if (expanded) {
            loadOptions();
        }
        moveFocus(Focus.TRIGGER);
    }

    private void moveFocus(Focus next) {
        if (focus == Focus.FILTER && next != Focus.FILTER) {
            filter.clearPreedit();
        }
        focus = next;
    }

    private void focusOptions() {
        moveFocus(Focus.OPTION);
        activeRow = preferredRow();
        scrollToActive();
    }

    private int preferredRow() {
        for (int i = 0; i < matches.size(); i++) {
            if (isSelected(matches.get(i).value())) {
                return i;
            }
        }
        return firstRow;
    }

    private static boolean isNavigation(int key) {
        return switch (key) {
            case KEY_UP, KEY_DOWN, KEY_LEFT, KEY_RIGHT, KEY_HOME, KEY_END,
                    KEY_PAGEUP, KEY_PAGEDOWN -> true;
            default -> false;
        };
    }

    private int nextRow(int key, int current) {
        int last = Math.max(0, matches.size() - 1);
        return switch (key) {
            case KEY_HOME -> 0;
            case KEY_END -> last;
            case KEY_UP, KEY_LEFT -> Math.max(current - 1, 0);
            case KEY_DOWN, KEY_RIGHT -> Math.min(current + 1, last);
            case KEY_PAGEUP -> Math.max(current - MAX_ROWS, 0);
            case KEY_PAGEDOWN -> Math.min(current + MAX_ROWS, last);
            default -> current;
        };
    }

    private void navigate(int key) {
        activeRow = nextRow(key, activeRow);
        scrollToActive();
    }

    private void scrollToActive() {
        if (activeRow < firstRow) {
            firstRow = activeRow;
        } else if (activeRow >= firstRow + visibleRows()) {
            firstRow = activeRow - visibleRows() + 1;
        }
    }

    private void scrollTo(int row) {
        firstRow = row;
        activeRow = Math.clamp(activeRow, firstRow, firstRow + visibleRows() - 1);
    }

    private void dragRail(float mouseY) {
        float progress = (mouseY - listY() - railGrab) / (listHeight() - thumbHeight());
        scrollTo(Math.round(Math.clamp(progress, 0f, 1f) * maxFirstRow()));
    }

    private float thumbY() {
        return listY() + (listHeight() - thumbHeight()) * firstRow / maxFirstRow();
    }

    private float thumbHeight() {
        return Math.max(8, listHeight() * visibleRows() / matches.size());
    }

    private int maxFirstRow() {
        return Math.max(0, matches.size() - MAX_ROWS);
    }

    private int visibleRows() {
        return Math.min(MAX_ROWS, matches.size());
    }

    private float listHeight() {
        return Math.max(1, visibleRows()) * optionHeight;
    }

    private float panelHeight() {
        return 2 * inset + listHeight() + (registry != null ? optionHeight + gap : 0)
                + (multiple != null ? clearHeight + gap : 0);
    }

    private float panelY() {
        return y + rowHeight + topMargin;
    }

    private float listY() {
        return panelY() + inset + (registry != null ? optionHeight + gap : 0);
    }

    private float innerWidth() {
        return Math.max(0, width - 2 * inset);
    }

    private float triggerX() {
        return x + width - triggerWidth;
    }

    private float triggerTrailingSpace() {
        return gap + arrowSlot + arrowInset;
    }

    float triggerCaptionWidth() {
        return triggerWidth - gap - triggerTrailingSpace();
    }

    float clearCaptionWidth() {
        return clearWidth - 2 * gap;
    }

    private static float captionBoxWidth(float advance, float padding, float pixel) {
        // Round outward and leave half a pixel of clearance for glyph rasterization.
        return (float) Math.ceil((advance + padding + pixel / 2) / pixel) * pixel;
    }

    private float clearX() {
        return x + width - inset - clearWidth;
    }

    private float clearY() {
        return listY() + listHeight() + gap;
    }

    private boolean hitTrigger(float px, float py) {
        return hit(px, py, triggerX(), y, triggerWidth, rowHeight);
    }

    private boolean hitList(float px, float py) {
        return hit(px, py, x + inset, listY(), innerWidth(), listHeight());
    }

    private boolean hitFilter(float px, float py) {
        return hit(px, py, x + inset, panelY() + inset, innerWidth(), optionHeight);
    }

    private boolean hitClear(float px, float py) {
        return hit(px, py, clearX(), clearY(), clearWidth, clearHeight);
    }

    private void positionFilter() {
        filter.position(x + 2 * inset, panelY() + inset, innerWidth() - 2 * inset, optionHeight);
    }

    private enum Focus { TRIGGER, FILTER, OPTION, CLEAR }

    private record Option<T>(T value, String name, String searchName, String searchId) { }
}
