/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.component.SettingControl;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class CategoryPanel {
    static final float WIDTH = 188;
    static final float HEADER_HEIGHT = 27;
    static final float MARGIN = 8;
    static final float GAP = 6;
    static final int FRAME_COLOR = 0xc996ccf5;
    static final int INK = 0xfff9fcff;
    private static final int HEADER_COLOR = 0x85193859;
    private static final int ROW_IDLE = 0x7d05193d;
    private static final int ROW_HOVER = 0x8f204165;
    private static final int ROW_ENABLED_HOVER = 0xd6a4d7fa;
    private static final int ROW_ENABLED_INK = 0xff102a40;
    private static final float MODULE_NAME_SIZE = 12.5f;
    private static final float MODULE_NAME_SPACING = -.3125f;
    private static final int SETTINGS_INK = 0xffc9d9e7;
    private static final int SETTINGS_BACKGROUND = 0x991d4674;
    private static final int SETTINGS_BORDER = 0xff2d415a;
    private static final Pattern SEARCH_SEPARATORS = Pattern.compile("[\\s_-]+", Pattern.UNICODE_CHARACTER_CLASS);

    final ModuleCategory category;
    final List<ModuleRow> rows;
    final String title;
    List<ModuleRow> filteredRows;
    ClickGuiState.Position position;
    boolean folded;
    float scroll;
    float unfilteredScroll;
    float left;
    float top;

    private float openProgress;
    private float maximumScroll;
    private float normalMaximumScroll;
    private float frame;
    private Rect bounds;
    private Rect header;
    private Rect fold;
    private Rect list;
    private Rect scrollbar;
    private Rect thumb;
    private List<RowLayout> rowLayouts = List.of();

    CategoryPanel(ModuleCategory category, List<Module> modules, ClickGuiState state) {
        this.category = category;
        String id = category.name().toLowerCase(Locale.ROOT);
        title = Character.toUpperCase(id.charAt(0)) + id.substring(1);
        final ClickGuiState.Panel saved = state.panel(category);
        position = saved.position();
        folded = saved.folded();
        scroll = (float) saved.scroll();
        unfilteredScroll = (float) saved.unfilteredScroll();
        rows = modules.stream().sorted(Comparator.comparing(Module::name, String.CASE_INSENSITIVE_ORDER))
                .map(module -> new ModuleRow(module, state)).toList();
        filteredRows = rows;
    }

    void collectOwners(Map<SettingControl, Module> owners) {
        for (ModuleRow row : rows) {
            for (Group group : row.groups) {
                group.controls.forEach(control -> owners.put(control, row.module));
            }
        }
    }

    static String normalizeSearch(String value) {
        return SEARCH_SEPARATORS.matcher(value.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    void filter(String needle) {
        if (needle.isEmpty()) {
            filteredRows = rows;
            return;
        }
        filteredRows = rows.stream().map(row -> new Match(row, row.rank(needle)))
                .filter(hit -> hit.rank() < 4)
                .sorted(Comparator.comparingInt(Match::rank)).map(Match::row).toList();
    }

    void place(GuiViewport view, float boardWidth, float boardHeight) {
        float width = view.snap(WIDTH);
        frame = Math.max(view.pixel(), view.snap(1));
        float defaultLeft = view.snap(MARGIN) + category.ordinal() * (width + view.snap(GAP));
        left = Math.clamp(view.snap(position == null ? defaultLeft : (float) position.x()), 0, boardWidth - width);
        top = Math.clamp(view.snap(position == null ? MARGIN : (float) position.y()), 0,
                Math.max(0, boardHeight - view.snap(HEADER_HEIGHT) - 4 * frame));
    }

    void dragTo(GuiViewport view, float boardWidth, float boardHeight, float x, float y) {
        float previousLeft = left;
        float previousTop = top;
        final ClickGuiState.Position previousPosition = position;
        position = new ClickGuiState.Position(view.snap(x), view.snap(y));
        place(view, boardWidth, boardHeight);
        if (left != previousLeft || top != previousTop) {
            position = new ClickGuiState.Position(left, top);
        } else {
            position = previousPosition;
        }
    }

    void layout(GuiViewport view, float horizontalScroll, SettingControl.Context context) {
        float x = left - horizontalScroll;
        float width = view.snap(WIDTH);
        header = new Rect(x + 2 * frame, top + 2 * frame, width - 4 * frame, view.snap(HEADER_HEIGHT));
        float foldHeight = view.snap(22);
        fold = new Rect(header.right() - view.snap(24),
                header.y() + view.snap((header.height() - foldHeight) / 2), view.snap(19), foldHeight);
        float available = Math.max(0, view.snap(view.height()) - header.bottom() - 2 * frame - view.snap(MARGIN));
        openProgress = context.animations().animate(this, !folded, Motion.REVEAL);
        for (ModuleRow row : filteredRows) {
            row.sample(context);
        }
        scroll = Math.max(0, view.snap(scroll));
        float scrollWidth = 0;
        float contentHeight = layoutContents(view, header.width());
        if (contentHeight > available || scroll > 0) {
            scrollWidth = view.snap(7);
            contentHeight = layoutContents(view, header.width() - scrollWidth);
        }

        // Retain a blank tail when folding content while scrolled. Moving up releases it.
        normalMaximumScroll = Math.max(0, view.snap(contentHeight - available));
        maximumScroll = Math.max(normalMaximumScroll, scroll);
        float listHeight = view.snap((scroll == 0 ? Math.min(contentHeight, available) : available) * openProgress);
        list = new Rect(header.x(), header.bottom(), header.width() - scrollWidth, listHeight);
        bounds = new Rect(x, top, width, header.bottom() + listHeight + 2 * frame - top);
        if (scrollWidth > 0 && listHeight > 0) {
            scrollbar = new Rect(list.right(), list.y(), scrollWidth, listHeight);
            float fullHeight = listHeight + maximumScroll;
            float thumbHeight = Math.min(listHeight, Math.max(view.snap(10),
                    view.snap(listHeight * listHeight / fullHeight)));
            float thumbTop = maximumScroll == 0 ? 0
                    : view.snap((listHeight - thumbHeight) * scroll / maximumScroll);
            thumb = new Rect(scrollbar.x(), scrollbar.y() + thumbTop, scrollbar.width(), thumbHeight);
        } else {
            scrollbar = null;
            thumb = null;
        }
    }

    private float layoutContents(GuiViewport view, float contentWidth) {
        float start = header.bottom() - scroll;
        float y = start;
        List<RowLayout> nextRows = new ArrayList<>();
        for (ModuleRow row : filteredRows) {
            float height = view.snap(Mth.lerp(row.enabledProgress, view.snap(21), view.snap(22.5f)));
            final Rect face = new Rect(header.x(), y, contentWidth, height);
            y += height;
            final List<GroupLayout> groups = new ArrayList<>();
            float settingsHeight = row.reveal > 0 || row.expanded
                    ? layoutSettings(view, row, header.x(), y, contentWidth, groups) : 0;
            final Rect settings = new Rect(header.x(), y, contentWidth, view.snap(settingsHeight * row.reveal));
            nextRows.add(new RowLayout(row, face, settings, groups));
            y += settings.height();
        }
        rowLayouts = nextRows;
        return view.snap(y - start);
    }

    private float layoutSettings(GuiViewport view, ModuleRow row, float x, float y, float width,
                                 List<GroupLayout> groups) {
        float start = y;
        float inset = view.snap(10);
        x += inset;
        width = Math.max(0, width - 2 * inset);
        y += frame + view.snap(8);
        for (final Group group : row.groups) {
            if (!group.definition.isVisible()) continue;
            final List<SettingControl> present = group.controls.stream()
                    .filter(control -> control.setting().isVisible()).toList();
            if (present.isEmpty()) {
                continue;
            }
            if (!groups.isEmpty()) {
                y += view.snap(10);
            }
            float titleHeight = view.snap(12.5f);
            final Rect title = new Rect(x, y, width, titleHeight);
            // Align the glyph with the controls and leave room for its focus outline.
            final Rect chevron = new Rect(title.right() - view.snap(12), y, view.snap(16), titleHeight);
            y = title.bottom();
            final List<ControlLayout> controls = new ArrayList<>();
            float controlY = y + view.snap(4);
            if (!group.folded || group.reveal > 0) {
                for (SettingControl control : present) {
                    control.layout(x, controlY, width);
                    float height = Math.max(0, view.snap(control.height()));
                    controls.add(new ControlLayout(control, new Rect(x, controlY, width, height)));
                    controlY += height;
                }
            }
            final Rect body = new Rect(x, y, width, view.snap((controlY - y) * group.reveal));
            groups.add(new GroupLayout(group, title, chevron, body, controls));
            y = body.bottom();
        }
        return groups.isEmpty() ? 0 : view.snap(y + frame + view.snap(9) - start);
    }

    Rect bounds() {
        return bounds;
    }

    Rect header() {
        return header;
    }

    Rect fold() {
        return fold;
    }

    Rect list() {
        return list;
    }

    Rect scrollbar() {
        return scrollbar;
    }

    Rect thumb() {
        return thumb;
    }

    RowLayout rowAt(float x, float y) {
        if (folded || !list.contains(x, y)) {
            return null;
        }
        for (RowLayout item : rowLayouts) {
            if (item.face().contains(x, y)) {
                return item;
            }
        }
        return null;
    }

    private RowLayout settingsAt(float x, float y) {
        if (folded || !list.contains(x, y)) {
            return null;
        }
        for (RowLayout item : rowLayouts) {
            if (item.row().expanded && item.settings().contains(x, y)) {
                return item;
            }
        }
        return null;
    }

    GroupLayout groupAt(float x, float y) {
        final RowLayout settings = settingsAt(x, y);
        if (settings == null) return null;
        for (GroupLayout group : settings.groups()) {
            if (group.title().contains(x, y) || group.chevron().contains(x, y)) {
                return group;
            }
        }
        return null;
    }

    ControlLayout controlAt(float x, float y) {
        final RowLayout settings = settingsAt(x, y);
        if (settings == null) return null;
        for (GroupLayout group : settings.groups()) {
            if (group.group().folded || !group.body().contains(x, y)) continue;
            for (ControlLayout item : group.controls()) {
                if (item.bounds().contains(x, y) && item.control().contains(x, y)) {
                    return item;
                }
            }
        }
        return null;
    }

    List<RowLayout> rowLayouts() {
        return rowLayouts;
    }

    boolean canRevealSettings(ModuleRow row) {
        return row.groups.stream().anyMatch(Group::isVisible);
    }

    void scrollBy(GuiViewport view, float amount) {
        scroll = Math.clamp(view.snap(scroll + amount), 0, Math.max(scroll, normalMaximumScroll));
    }

    void scrollThumb(GuiViewport view, float scroll) {
        this.scroll = view.snap(scroll);
    }

    float maximumScroll() {
        return maximumScroll;
    }

    void reveal(GuiViewport view, float targetY) {
        float edge = view.snap(5);
        if (targetY < list.y() + edge) {
            scrollBy(view, targetY - list.y() - edge);
        } else if (targetY > list.bottom() - edge) {
            scrollBy(view, targetY - list.bottom() + edge);
        }
    }

    void snapshot(Set<String> modules, Set<String> foldedGroups, Set<String> editors,
                  Map<String, ClickGuiState.ChoiceList> choices) {
        for (ModuleRow row : rows) {
            if (row.expanded) {
                modules.add(row.module.id());
            }
            for (final Group group : row.groups) {
                if (group.folded) {
                    foldedGroups.add(group.id);
                }
                for (SettingControl control : group.controls) {
                    String id = ClickGuiState.editorId(row.module, control.setting());
                    if (control.expanded()) {
                        editors.add(id);
                    }
                    final ClickGuiState.ChoiceList choiceList = control.choiceList();
                    if (choiceList != null && !choiceList.equals(ClickGuiState.ChoiceList.DEFAULT)) {
                        choices.put(id, choiceList);
                    }
                }
            }
        }
    }

    @SuppressWarnings("try")
    void draw(GuiCanvas paint, SettingControl.Context context, RowLayout hoveredRow, ControlLayout hoveredControl,
              float mouseX, float mouseY, Object keyboardFocus, boolean filtering) {
        paint.backdrop(bounds.x(), bounds.y(), bounds.width(), bounds.height());
        paint.outline(bounds.x(), bounds.y(), bounds.width(), bounds.height(), 0, frame, FRAME_COLOR);
        fill(paint, header, HEADER_COLOR);
        float center = header.y() + header.height() / 2;
        final float titleSize = 13;
        final float titleSpacing = -.325f;
        final float titleWidth = FontRenderer.width(title, titleSize, Weight.BOLD, titleSpacing);
        paint.text(title, header.x() + (header.width() - titleWidth) / 2, baseline(center, titleSize, Weight.BOLD),
                titleSize, Weight.BOLD, INK, titleSpacing);
        if (filtering) {
            String count = Integer.toString(filteredRows.size());
            float countRight = fold.x() - paint.snap(7);
            paint.text(count, countRight - FontRenderer.width(count, 10, Weight.REGULAR),
                    baseline(center, 10, Weight.REGULAR), 10, Weight.REGULAR, 0xffe5f3ff);
        }
        drawFold(paint, fold, openProgress, keyboardFocus == this);
        if (list.height() <= 0) {
            return;
        }
        try (final GuiCanvas.Clip ignored = paint.clip(list.x(), list.y(), list.width(), list.height())) {
            for (RowLayout item : rowLayouts) {
                if (list.overlaps(item.face())) {
                    item.row().sampleHover(context, hoveredRow == item);
                    if (item.row().hover == 0) {
                        drawRow(paint, item, 0, keyboardFocus == item.row());
                    }
                } else {
                    item.row().sampleHover(context, false);
                }
                if (list.overlaps(item.settings())) {
                    drawSettings(paint, context, item, hoveredControl, mouseX, mouseY, keyboardFocus);
                }
            }
            for (RowLayout item : rowLayouts) {
                if (item.row().hover > 0 && list.overlaps(item.face()) && item != hoveredRow) {
                    drawRow(paint, item, item.row().hover, keyboardFocus == item.row());
                }
            }
            if (hoveredRow != null && hoveredRow.row().hover > 0) {
                drawRow(paint, hoveredRow, hoveredRow.row().hover, keyboardFocus == hoveredRow.row());
            }
        }
        if (scrollbar != null) {
            fill(paint, scrollbar, ROW_IDLE);
            fill(paint, thumb, 0xff607989);
        }
    }

    private void drawFold(GuiCanvas paint, Rect button, float progress, boolean focused) {
        float centerX = button.x() + button.width() / 2;
        float centerY = button.y() + button.height() / 2 - progress;
        double angle = -Math.PI / 2 + progress * Math.PI / 2;
        float cosine = (float) Math.cos(angle);
        float sine = (float) Math.sin(angle);
        float radius = 3.5f;
        float halfHeight = radius / 2;
        float x1 = centerX - radius * cosine + halfHeight * sine;
        float y1 = centerY - radius * sine - halfHeight * cosine;
        float x2 = centerX - halfHeight * sine;
        float y2 = centerY + halfHeight * cosine;
        float x3 = centerX + radius * cosine + halfHeight * sine;
        float y3 = centerY + radius * sine - halfHeight * cosine;
        paint.line(x1, y1, x2, y2, frame, 0xffc3e1f8);
        paint.line(x2, y2, x3, y3, frame, 0xffc3e1f8);
        if (focused) {
            float pad = paint.snap(1);
            paint.outline(button.x(), button.y() + pad, button.width(), button.height() - 2 * pad, 0, frame,
                    0xffc1d9e8);
        }
    }

    @SuppressWarnings("try")
    private void drawSettings(GuiCanvas paint, SettingControl.Context context, RowLayout item,
                              ControlLayout hovered, float mouseX, float mouseY, Object keyboardFocus) {
        final Rect settings = item.settings();
        if (settings.height() <= 0) {
            return;
        }
        try (final GuiCanvas.Clip ignored = paint.clip(settings.x(), settings.y(), settings.width(), settings.height())) {
            fill(paint, settings, SETTINGS_BACKGROUND);
            paint.rect(settings.x(), settings.y(), settings.width(), frame, SETTINGS_BORDER);
            float end = settings.bottom();
            if (item.row().reveal >= 1) {
                paint.rect(settings.x(), end - frame, settings.width(), frame, SETTINGS_BORDER);
            }
            final Rect clip = settings.intersect(list);
            for (GroupLayout group : item.groups()) {
                if (clip.overlaps(group.title())) {
                    drawDivider(paint, group, keyboardFocus == group.group());
                }
                final Rect body = clip.intersect(group.body());
                if (body.height() <= 0) continue;
                try (final GuiCanvas.Clip groupClip = paint.clip(body.x(), body.y(), body.width(), body.height())) {
                    for (ControlLayout layout : group.controls()) {
                        if (body.overlaps(layout.bounds())) {
                            boolean hover = layout == hovered;
                            layout.control().draw(paint, context, hover ? mouseX : -1, hover ? mouseY : -1);
                        }
                    }
                }
            }
        }
    }

    private void drawDivider(GuiCanvas paint, GroupLayout group, boolean focused) {
        final Rect box = group.title();
        final Rect chevron = group.chevron();
        final float pad = paint.snap(6);
        final float textRight = chevron.x() - pad;
        String title = group.group().title;
        float textWidth = FontRenderer.width(title, 10, Weight.MEDIUM);
        if (textWidth > textRight - box.x()) {
            title = fitLabel(title, textRight - box.x(), 10, Weight.MEDIUM, 0);
            textWidth = FontRenderer.width(title, 10, Weight.MEDIUM);
        }
        final float textX = Math.min(box.x() + (box.width() - textWidth) / 2, textRight - textWidth);
        final float ruleStart = paint.snap(textX + textWidth + pad);
        float centerY = box.y() + box.height() / 2;
        final FontRenderer.InkBounds ink = FontRenderer.inkBounds("H", 10, Weight.MEDIUM);
        float ruleTop = box.y() + (float) Math.floor((box.height() - frame) / 2 / paint.pixel() + 0.0001)
                * paint.pixel();
        paint.rect(box.x(), ruleTop, paint.snap(textX - box.x() - pad), frame, FRAME_COLOR);
        paint.rect(ruleStart, ruleTop, chevron.x() - ruleStart, frame, FRAME_COLOR);
        paint.text(title, textX,
                centerY - (ink.top() + ink.bottom()) / 2, 10, Weight.MEDIUM, SETTINGS_INK);
        drawFold(paint, chevron, group.group().reveal, focused);
    }

    @SuppressWarnings("try")
    private void drawRow(GuiCanvas paint, RowLayout item, float hover, boolean focused) {
        final Rect face = item.face();
        final ModuleRow row = item.row();
        float enabled = row.enabledProgress;
        float colorHover = hover > 0 ? row.hoverColor : 0;
        int idle = interpolate(ROW_IDLE, FRAME_COLOR, enabled);
        int highlighted = interpolate(ROW_HOVER, ROW_ENABLED_HOVER, enabled);
        int background = interpolate(idle, highlighted, colorHover);
        float stretch = face.height() * .015f * hover;
        float faceY = face.y() - stretch;
        float faceHeight = face.height() + 2 * stretch;
        if (hover > 0) {
            float spread = Math.max(paint.pixel(), paint.snap(3));
            int shadow = (Math.round(128 * hover) << 24) | 0x050a10;
            paint.gradient(face.x(), faceY - spread, face.width(), spread, 0x00050a10, shadow);
            paint.gradient(face.x(), faceY + faceHeight, face.width(), spread, shadow, 0x00050a10);
        }
        paint.rect(face.x(), faceY, face.width(), faceHeight, background);
        if (focused) {
            float inset = paint.snap(2);
            paint.outline(face.x() + inset, faceY + inset, face.width() - 2 * inset, faceHeight - 2 * inset,
                    0, frame, 0xffc1d9e8);
        }
        int ink = interpolate(INK, ROW_ENABLED_INK, enabled);
        float center = face.y() + face.height() / 2;
        float pad = paint.snap(8);
        float left = face.x() + pad;
        float right = face.right() - pad;
        float nameRight = right;
        float textStretch = 1 + .03f * hover;
        String bind = row.bindLabel();
        if (!bind.isEmpty()) {
            float bindWidth = FontRenderer.width(bind, 9, Weight.MEDIUM);
            float bindBaseline = baseline(center - 1.125f, 9, Weight.MEDIUM);
            stretchText(paint, bind, right - bindWidth * textStretch, bindBaseline,
                    9, Weight.MEDIUM, ink, 0, textStretch);
            nameRight = right - bindWidth * textStretch - paint.snap(4);
        }
        float nameWidth = Math.max(0, nameRight - left);
        if (nameWidth > 0) {
            String name = fitLabel(row.module.name(), nameWidth / textStretch,
                    MODULE_NAME_SIZE, Weight.REGULAR, MODULE_NAME_SPACING);
            float baseline = baseline(center, MODULE_NAME_SIZE, Weight.REGULAR);
            try (final GuiCanvas.Clip ignored = paint.clip(left, faceY, nameWidth, faceHeight)) {
                stretchText(paint, name, left, baseline, MODULE_NAME_SIZE, Weight.REGULAR, ink,
                        MODULE_NAME_SPACING, textStretch);
            }
        }
    }

    private static String fitLabel(String label, float width, float size, Weight weight, float spacing) {
        if (FontRenderer.width(label, size, weight, spacing) <= width) {
            return label;
        }
        // Module and setting group names use ASCII.
        for (int end = label.length() - 1; end >= 0; end--) {
            final String shortened = label.substring(0, end) + "…";
            if (FontRenderer.width(shortened, size, weight, spacing) <= width) {
                return shortened;
            }
        }
        return "";
    }

    private static void stretchText(GuiCanvas paint, String label, float x, float y, float size,
                                    Weight weight, int color, float spacing, float stretch) {
        final Matrix3x2fStack pose = paint.graphics().pose();
        pose.pushMatrix().translate(x, 0).scale(stretch, 1).translate(-x, 0);
        try {
            paint.text(label, x, y, size, weight, color, spacing);
        } finally {
            pose.popMatrix();
        }
    }

    private static float baseline(float center, float size, Weight weight) {
        return center - size / 2 + FontRenderer.baseline(size, weight, size);
    }

    private static void fill(GuiCanvas paint, Rect box, int color) {
        paint.rect(box.x(), box.y(), box.width(), box.height(), color);
    }

    private static int interpolate(int from, int to, float progress) {
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            result |= Math.round(Mth.lerp(progress, (float) ((from >>> shift) & 255), (float) ((to >>> shift) & 255))) << shift;
        }
        return result;
    }

    record RowLayout(ModuleRow row, Rect face, Rect settings, List<GroupLayout> groups) {}

    record ControlLayout(SettingControl control, Rect bounds) {}

    record GroupLayout(Group group, Rect title, Rect chevron, Rect body, List<ControlLayout> controls) {}

    private record Match(ModuleRow row, int rank) {}

    static final class Group {
        final ModuleRow row;
        boolean folded;
        private final SettingGroup definition;
        private final String id;
        private final String title;
        private final List<SettingControl> controls;
        private float reveal;

        private Group(ModuleRow row, String id, SettingGroup settings, List<SettingControl> controls, boolean folded) {
            this.row = row;
            this.id = id;
            definition = settings;
            this.title = settings.displayName().toUpperCase(Locale.ROOT);
            this.controls = controls;
            this.folded = folded;
        }

        boolean isVisible() {
            return definition.isVisible() && controls.stream().map(SettingControl::setting).anyMatch(Setting::isVisible);
        }

        private void sample(SettingControl.Context context) {
            reveal = context.animations().animate(this, !folded, Motion.REVEAL);
            if (!folded || reveal > 0) {
                for (SettingControl control : controls) {
                    if (control.setting().isVisible()) {
                        control.sample(context);
                    }
                }
            }
        }
    }

    static final class ModuleRow {
        final Module module;
        final List<Group> groups;
        boolean expanded;
        private final String name;
        private final List<String> keywords;
        private final Object enabledChannel = new Object();
        private final Object hoverChannel = new Object();
        private final Object hoverColorChannel = new Object();
        private float enabledProgress;
        private float hover;
        private float hoverColor;
        private float reveal;
        private Keybind lastBind;
        private String bindLabel = "";

        private ModuleRow(Module module, ClickGuiState state) {
            this.module = module;
            expanded = state.expandedModules().contains(module.id());
            name = normalizeSearch(module.name());
            List<String> words = new ArrayList<>();
            words.add(normalizeSearch(module.description()));
            groups = module.groups().stream().map(group -> {
                final String groupId = module.id() + "/" + group.id();
                final List<SettingControl> controls = group.settings().stream().map(setting -> {
                    words.add(normalizeSearch(setting.displayName()));
                    setting.description().map(CategoryPanel::normalizeSearch).ifPresent(words::add);
                    final String id = ClickGuiState.editorId(module, setting);
                    return SettingControl.create(setting, state.choiceList(id), state.expandedEditors().contains(id));
                }).toList();
                return new Group(this, groupId, group, controls,
                        state.foldedGroups().contains(groupId));
            }).toList();
            keywords = List.copyOf(words);
        }

        private int rank(String needle) {
            if (name.equals(needle)) return 0;
            if (name.startsWith(needle)) return 1;
            if (name.contains(needle)) return 2;
            return keywords.stream().anyMatch(word -> word.contains(needle)) ? 3 : 4;
        }

        private void sample(SettingControl.Context context) {
            enabledProgress = context.animations().animate(enabledChannel, module.isEnabled(), Motion.STANDARD);
            reveal = context.animations().animate(this, expanded, Motion.REVEAL);
            if (expanded || reveal > 0) {
                for (Group group : groups) {
                    group.sample(context);
                }
            }
        }

        boolean hasOpenGroup(SettingControl control) {
            return groups.stream().anyMatch(group -> !group.folded && group.definition.isVisible()
                    && group.controls.contains(control));
        }

        private void sampleHover(SettingControl.Context context, boolean target) {
            hover = context.animations().animate(hoverChannel, target, Motion.STANDARD, 0);
            hoverColor = context.animations().animate(hoverColorChannel, target, Motion.HOVER_COLOR, 0);
        }

        private String bindLabel() {
            if (!module.isToggleable()) {
                return "";
            }
            Keybind bind = module.keybind();
            if (bind.equals(lastBind)) {
                return bindLabel;
            }
            lastBind = bind;
            if (!bind.isBound()) {
                bindLabel = "";
                return bindLabel;
            }
            StringBuilder label = new StringBuilder("[");
            int modifiers = bind.modifiers();
            if ((modifiers & InputConstants.MOD_CONTROL) != 0) {
                label.append("CTRL+");
            }
            if ((modifiers & InputConstants.MOD_ALT) != 0) {
                label.append("ALT+");
            }
            if ((modifiers & InputConstants.MOD_SHIFT) != 0) {
                label.append("SHIFT+");
            }
            if ((modifiers & InputConstants.MOD_SUPER) != 0) {
                label.append("SUPER+");
            }
            bindLabel = label.append(bind.key().getDisplayName().getString().toUpperCase(Locale.ROOT))
                    .append(']').toString();
            return bindLabel;
        }
    }
}
