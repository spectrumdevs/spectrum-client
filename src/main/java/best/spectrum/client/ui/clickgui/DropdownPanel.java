/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.module.setting.SettingGroup;
import best.spectrum.client.ui.component.ActionButton;
import best.spectrum.client.ui.component.SettingControl;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import best.spectrum.client.util.render.font.FontRenderer;
import best.spectrum.client.util.render.font.FontRenderer.Weight;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static best.spectrum.client.ui.component.TextBuffer.searchKey;

class DropdownPanel {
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
    private static final float ROW_NAME_SIZE = 12.5f;
    private static final float ROW_NAME_SPACING = -.3125f;
    private static final int SETTINGS_INK = 0xffc9d9e7;
    private static final int SETTINGS_BACKGROUND = 0x991d4674;
    private static final int SETTINGS_BORDER = 0xff2d415a;

    List<Row> rows;
    final String title;
    List<Row> filteredRows;
    SettingControl footer;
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
    private ControlLayout footerLayout;
    private List<RowLayout> rowLayouts = List.of();
    private Row opening;

    DropdownPanel(String title, ClickGuiState.Panel saved, List<? extends Row> rows) {
        this.title = title;
        position = saved.position();
        folded = saved.folded();
        scroll = (float) saved.scroll();
        unfilteredScroll = (float) saved.unfilteredScroll();
        this.rows = List.copyOf(rows);
        filteredRows = this.rows;
    }

    void collectOwners(Map<SettingControl, Row> owners) {
        for (Row row : rows) {
            for (Group group : row.groups) {
                group.controls.forEach(control -> owners.put(control, row));
            }
        }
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

    float defaultLeft(GuiViewport view, float width) {
        return (view.width() - width) / 2;
    }

    float defaultTop(GuiViewport view) {
        // Center the initial list without moving the header when a row opens or closes.
        final float height = 4 * frame + view.snap(HEADER_HEIGHT) + rows.size() * view.snap(22.5f);
        return (view.height() - height) / 2;
    }

    void place(GuiViewport view, float boardWidth, float boardHeight) {
        final float width = view.snap(WIDTH);
        frame = Math.max(view.pixel(), view.snap(1));
        final float x = position == null ? defaultLeft(view, width) : (float) position.x();
        final float y = position == null ? defaultTop(view) : (float) position.y();
        final float firstRow = PanelSwitcher.bounds(view).bottom() + view.snap(MARGIN);
        left = Math.clamp(view.snap(x), 0, Math.max(0, boardWidth - width));
        top = Math.clamp(view.snap(y), firstRow,
                Math.max(firstRow, boardHeight - view.snap(HEADER_HEIGHT) - 4 * frame));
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
        for (Row row : filteredRows) {
            row.sample(context);
        }
        if (footer != null) {
            footer.sample(context);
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
        if (opening != null) {
            final float previousScroll = scroll;
            revealSettings(view, available);
            if (scroll != previousScroll) {
                layoutContents(view, header.width() - scrollWidth);
            }
        }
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
        for (Row row : filteredRows) {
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
        footerLayout = null;
        if (footer != null) {
            final float inset = view.snap(5);
            final Rect bounds = new Rect(header.x() + inset, y + inset, contentWidth - 2 * inset,
                    view.snap(footer.height()));
            footer.layout(bounds.x(), bounds.y(), bounds.width());
            footerLayout = new ControlLayout(footer, bounds);
            y = bounds.bottom() + inset;
        }
        return view.snap(y - start);
    }

    private float layoutSettings(GuiViewport view, Row row, float x, float y, float width,
                                 List<GroupLayout> groups) {
        float start = y;
        float inset = view.snap(10);
        x += inset;
        width = Math.max(0, width - 2 * inset);
        float precedingVisibility = 0;
        for (final Group group : row.groups) {
            if (group.visibility <= 0) continue;
            final float gap = Mth.lerp(precedingVisibility, frame + view.snap(8), view.snap(10));
            precedingVisibility = Math.max(precedingVisibility, group.visibility);
            y += view.snap(gap * group.visibility);
            final float titleHeight = view.snap(12.5f);
            final float bodyTop = y + titleHeight;
            final List<ControlLayout> controls = new ArrayList<>();
            float controlY = bodyTop + view.snap(4 * group.visibility);
            if (group.reveal > 0) {
                for (final SettingControl control : group.controls) {
                    if (control.visibility() <= 0) continue;
                    control.layout(x, controlY, width);
                    final float height = Math.max(0, view.snap(control.height() * control.visibility()));
                    controls.add(new ControlLayout(control, new Rect(x, controlY, width, height)));
                    controlY += height;
                }
            }
            // Reveal the group from the top, keeping the title intact until the body has closed.
            final float height = view.snap(titleHeight * group.visibility + (controlY - bodyTop) * group.reveal);
            final Rect title = new Rect(x, y, width, Math.min(titleHeight, height));
            final Rect chevron = new Rect(title.right() - view.snap(12), y, view.snap(16), title.height());
            final Rect body = new Rect(x, title.bottom(), width, height - title.height());
            groups.add(new GroupLayout(group, title, chevron, body, controls));
            y = body.bottom();
        }
        return view.snap(y - start + (frame + view.snap(9)) * precedingVisibility);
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
            if (!group.group().isVisible()) continue;
            if (group.title().contains(x, y) || group.chevron().contains(x, y)) {
                return group;
            }
        }
        return null;
    }

    ControlLayout controlAt(float x, float y) {
        if (!folded && footerLayout != null && list.contains(x, y) && footerLayout.bounds().contains(x, y)) {
            return footerLayout;
        }
        final RowLayout settings = settingsAt(x, y);
        if (settings == null) return null;
        for (GroupLayout group : settings.groups()) {
            if (group.group().folded || !group.body().contains(x, y) || !group.group().isVisible()) continue;
            for (ControlLayout item : group.controls()) {
                if (item.bounds().contains(x, y) && item.control().isVisible() && item.control().contains(x, y)) {
                    return item;
                }
            }
        }
        return null;
    }

    List<RowLayout> rowLayouts() {
        return rowLayouts;
    }

    boolean canRevealSettings(Row row) {
        return row.groups.stream().anyMatch(Group::isVisible);
    }

    void openSettings(Row row) {
        folded = false;
        row.expanded = true;
        row.groups.forEach(group -> group.folded = false);
        opening = row;
    }

    private void revealSettings(GuiViewport view, float available) {
        final Row target = opening;
        opening = null;
        if (folded || !target.expanded) return;
        for (final RowLayout item : rowLayouts) {
            if (item.row() != target) continue;
            // Follow the expanding controls, keeping the name visible even in a short panel.
            final float top = item.face().y() - header.bottom();
            final float overflow = item.settings().bottom() - header.bottom() - available;
            scrollBy(view, Math.min(top, Math.max(0, overflow)));
            if (target.reveal < 1 || item.groups().stream().map(GroupLayout::group)
                    .anyMatch(group -> !group.folded && group.reveal < 1)) {
                opening = target;
            }
            break;
        }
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

    void revealFooter(GuiViewport view) {
        final Rect box = footerLayout.bounds();
        reveal(view, Math.min(box.bottom(), box.y() + Math.max(0, list.height() - view.snap(10))));
    }

    ClickGuiState.Panel placement() {
        return new ClickGuiState.Panel(position, folded, scroll, unfilteredScroll);
    }

    void snapshot(Set<String> modules, Set<String> foldedGroups, Set<String> editors,
                  Map<String, ClickGuiState.ChoiceList> choices) {
        for (Row row : rows) {
            if (row.expanded) {
                modules.add(row.id);
            }
            for (final Group group : row.groups) {
                if (group.folded) {
                    foldedGroups.add(group.id);
                }
                for (SettingControl control : group.controls) {
                    if (control.setting() == null) continue;
                    final String id = ClickGuiState.editorId(row.id, control.setting());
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
            if (footerLayout != null && list.overlaps(footerLayout.bounds())) {
                final boolean hover = hoveredControl == footerLayout;
                footerLayout.control().draw(paint, context, hover ? mouseX : -1, hover ? mouseY : -1);
            }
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
                    final Rect title = group.title();
                    try (final GuiCanvas.Clip titleClip = group.group().visibility < 1
                            ? paint.clip(settings.x(), title.y(), settings.width(), title.height()) : null) {
                        drawDivider(paint, group, keyboardFocus == group.group());
                    }
                }
                final Rect body = clip.intersect(group.body());
                if (body.height() <= 0) continue;
                try (final GuiCanvas.Clip groupClip = paint.clip(body.x(), body.y(), body.width(), body.height())) {
                    for (ControlLayout layout : group.controls()) {
                        final Rect bounds = layout.bounds();
                        if (!body.overlaps(bounds)) continue;
                        final boolean hover = layout == hovered;
                        try (final GuiCanvas.Clip controlClip = layout.control().visibility() < 1
                                ? paint.clip(bounds.x(), bounds.y(), bounds.width(), bounds.height()) : null) {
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
        final Row row = item.row();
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
        final String bind = fitBind(row.bindLabel(), (right - left) * .6f / textStretch);
        if (!bind.isEmpty()) {
            final float bindWidth = FontRenderer.width(bind, 9, Weight.MEDIUM);
            float bindBaseline = baseline(center - 1.125f, 9, Weight.MEDIUM);
            stretchText(paint, bind, right - bindWidth * textStretch, bindBaseline,
                    9, Weight.MEDIUM, ink, 0, textStretch);
            nameRight = right - bindWidth * textStretch - paint.snap(4);
        }
        float nameWidth = Math.max(0, nameRight - left);
        if (nameWidth > 0) {
            String name = fitLabel(row.label, nameWidth / textStretch,
                    ROW_NAME_SIZE, Weight.REGULAR, ROW_NAME_SPACING);
            float baseline = baseline(center, ROW_NAME_SIZE, Weight.REGULAR);
            try (final GuiCanvas.Clip ignored = paint.clip(left, faceY, nameWidth, faceHeight)) {
                stretchText(paint, name, left, baseline, ROW_NAME_SIZE, Weight.REGULAR, ink,
                        ROW_NAME_SPACING, textStretch);
            }
        }
    }

    private static String fitBind(String label, float width) {
        if (label.isEmpty() || FontRenderer.width(label, 9, Weight.MEDIUM) <= width) return label;
        // Keep the module identifiable. Its expanded key field always shows the whole chord.
        final int lastModifier = label.lastIndexOf('+');
        if (lastModifier < 0) return "[…]";
        final String compact = "[…" + label.substring(lastModifier);
        return FontRenderer.width(compact, 9, Weight.MEDIUM) <= width ? compact : "[…]";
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

    record RowLayout(Row row, Rect face, Rect settings, List<GroupLayout> groups) {}

    record ControlLayout(SettingControl control, Rect bounds) {}

    record GroupLayout(Group group, Rect title, Rect chevron, Rect body, List<ControlLayout> controls) {}

    private record Match(Row row, int rank) {}

    static final class Group {
        final Row row;
        boolean folded;
        private final SettingGroup definition;
        private final String id;
        private final String title;
        private final List<SettingControl> controls;
        private final Object visibilityChannel = new Object();
        private float visibility;
        private float reveal;

        private Group(Row row, String id, SettingGroup settings, List<SettingControl> controls, boolean folded) {
            this.row = row;
            this.id = id;
            definition = settings;
            this.title = settings.displayName().toUpperCase(Locale.ROOT);
            this.controls = controls;
            this.folded = folded;
        }

        boolean isVisible() {
            return definition.isVisible() && controls.stream().anyMatch(SettingControl::isVisible);
        }

        private void sample(SettingControl.Context context) {
            final boolean enabled = definition.isVisible();
            reveal = context.animations().animate(this, enabled && !folded, Motion.REVEAL);
            boolean hasContent = false;
            for (final SettingControl control : controls) {
                // Keep the last child layout while the entire group folds away.
                if (enabled) {
                    final boolean visible = control.isVisible();
                    hasContent |= visible;
                    control.sampleVisibility(context, visible);
                }
                if (reveal > 0 && control.visibility() > 0) {
                    control.sample(context);
                }
            }
            visibility = context.animations().animate(visibilityChannel, hasContent, Motion.REVEAL);
        }
    }

    abstract static class Row {
        private final String id;
        private final String label;
        final List<Group> groups;
        boolean expanded;
        private final String name;
        private final String description;
        private final String searchId;
        private final Object enabledChannel = new Object();
        private final Object hoverChannel = new Object();
        private final Object hoverColorChannel = new Object();
        private float enabledProgress;
        private float hover;
        private float hoverColor;
        private float reveal;

        Row(String id, String label, String description, List<SettingGroup> settings, ClickGuiState state) {
            this.id = id;
            this.label = label;
            expanded = state.expandedModules().contains(id);
            name = searchKey(label);
            searchId = searchKey(id);
            this.description = searchKey(description);
            groups = settings.stream().map(group -> {
                final String groupId = id + "/" + group.id();
                final List<SettingControl> controls = new ArrayList<>();
                for (final Setting<?> setting : group.settings()) {
                    final String editorId = ClickGuiState.editorId(id, setting);
                    controls.add(SettingControl.create(setting, state.choiceList(editorId),
                            state.expandedEditors().contains(editorId)));
                }
                return new Group(this, groupId, group, controls,
                        state.foldedGroups().contains(groupId));
            }).toList();
        }

        abstract boolean isEnabled();

        SettingControl controlFor(Setting<?> setting) {
            return groups.stream().flatMap(group -> group.controls.stream())
                    .filter(control -> control.setting() == setting).findFirst().orElseThrow();
        }

        void addAction(ActionButton action) {
            groups.getLast().controls.add(action);
        }

        boolean isToggleable() {
            return true;
        }

        String bindLabel() {
            return "";
        }

        private int rank(String needle) {
            if (name.equals(needle) || searchId.equals(needle)) return 0;
            if (name.startsWith(needle)) return 1;
            if (name.contains(needle) || searchId.contains(needle)) return 2;
            if (description.contains(needle)) return 3;
            for (final Group group : groups) {
                if (!group.isVisible()) continue;
                for (final Setting<?> setting : group.definition.settings()) {
                    if (setting.isVisible() && (searchKey(setting.displayName()).contains(needle)
                            || searchKey(setting.description().orElse("")).contains(needle))) return 3;
                }
            }
            return 4;
        }

        private void sample(SettingControl.Context context) {
            enabledProgress = context.animations().animate(enabledChannel, isEnabled(), Motion.STANDARD);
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
    }
}
