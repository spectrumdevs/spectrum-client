/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.config.ClickGuiState;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.impl.client.modules.HUD;
import best.spectrum.client.module.setting.Setting;
import best.spectrum.client.ui.clickgui.CategoryPanel.ModuleRow;
import best.spectrum.client.ui.clickgui.DropdownPanel.ControlLayout;
import best.spectrum.client.ui.clickgui.DropdownPanel.Group;
import best.spectrum.client.ui.clickgui.DropdownPanel.GroupLayout;
import best.spectrum.client.ui.clickgui.DropdownPanel.Row;
import best.spectrum.client.ui.clickgui.DropdownPanel.RowLayout;
import best.spectrum.client.ui.clickgui.screen.ClickGuiController;
import best.spectrum.client.ui.component.ActionButton;
import best.spectrum.client.ui.component.Dropdown;
import best.spectrum.client.ui.component.KeybindControl;
import best.spectrum.client.ui.component.SettingControl;
import best.spectrum.client.ui.component.SettingControl.ImeBounds;
import best.spectrum.client.ui.component.TextBuffer;
import best.spectrum.client.util.ChatFormatter;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.animation.AnimationManager.Motion;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.PreeditEvent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static best.spectrum.client.ui.clickgui.DropdownPanel.GAP;
import static best.spectrum.client.ui.clickgui.DropdownPanel.MARGIN;
import static best.spectrum.client.ui.clickgui.DropdownPanel.WIDTH;
import static com.mojang.blaze3d.platform.InputConstants.KEY_DOWN;
import static com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_LSHIFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_RSHIFT;
import static com.mojang.blaze3d.platform.InputConstants.KEY_TAB;
import static com.mojang.blaze3d.platform.InputConstants.KEY_UP;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE;
import static com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT;

public final class ClickGuiOverlay {
    private static final float VERTICAL_WHEEL_STEP = 48;
    private static final float HORIZONTAL_WHEEL_STEP = 60;
    private static final Object CLEAR_SEARCH = new Object();

    private final Minecraft minecraft;
    private final ModuleManager modules;
    private final ConfigManager config;
    private final AnimationManager animations = new AnimationManager();
    private final Map<ModuleCategory, CategoryPanel> panels = new EnumMap<>(ModuleCategory.class);
    private final List<CategoryPanel> stack = new ArrayList<>();
    private final Map<SettingControl, Row> controlOwners = new IdentityHashMap<>();
    private final SearchBar search = new SearchBar();
    private final SettingControl.Context context = new ControlContext();
    private final HUD hud;
    private final HudEditor editor;
    private final CategoryPanel clonePanel;
    private final ActionButton cloneButton = new ActionButton("Clone Module", this::openClonePicker);
    private List<Module> clones;

    private boolean editingHud;
    private int shiftOpener = -1;
    private GuiViewport viewport;
    private double scalePercent;
    private float boardWidth;
    private float boardHeight;
    private float horizontalScroll;
    private Rect horizontalTrack;
    private Rect horizontalThumb;
    private boolean searchOpen;
    private String needle;
    private String filteredQuery;
    private boolean active;
    private boolean composing;
    private SettingControl focus;
    private SettingControl capture;
    private SettingControl dispatched;
    private int pointerButton;
    private int captureButton;
    private int modifiers;
    private Object keyboardFocus;
    private boolean focusVisible;
    private Object pressedTarget;
    private PanelDrag panelDrag;
    private ScrollDrag scrollDrag;
    private float mouseX;
    private float mouseY;

    public ClickGuiOverlay(Minecraft minecraft) {
        this.minecraft = minecraft;
        modules = ModuleManager.getInstance();
        config = ConfigManager.getInstance();
        final ClickGuiState state = config.clickGuiState();
        hud = modules.find(HUD.class).orElseThrow();
        editor = new HudEditor(hud, state);
        editor.panel.collectOwners(controlOwners);
        for (ModuleCategory category : modules.categories()) {
            final CategoryPanel panel = new CategoryPanel(category, modules.modules(category), state, this::removeClone);
            panels.put(category, panel);
            panel.collectOwners(controlOwners);
        }
        clonePanel = panels.get(ModuleCategory.CLONE);
        clonePanel.footer = cloneButton;
        clones = modules.modules(ModuleCategory.CLONE);
        for (ModuleCategory category : state.stack()) {
            stack.add(panels.get(category));
        }
        horizontalScroll = (float) state.horizontalScroll();
        searchOpen = state.searchOpen();
        filteredQuery = state.query();
        search.query(filteredQuery);
        needle = TextBuffer.searchKey(filteredQuery);
        panels.values().forEach(panel -> panel.filter(needle));
    }

    public void opened() {
        active = true;
        editingHud = false;
        shiftOpener = -1;
        modifiers = 0;
        animations.clear();
        animations.beginFrame(config.clickGuiSettings().animationsEnabled());
        refreshClones(config.clickGuiState());
        layout(currentViewport());
        if (searchOpen) {
            context.focus(search);
        }
    }

    public void closing() {
        if (!active) {
            return;
        }
        active = false;
        if (capture != null) {
            SettingControl owner = capture;
            dispatch(owner, () -> owner.mouseReleased(context, mouseX, mouseY, captureButton, modifiers));
        }
        context.focus(null);
        cancelPointer();
        keyboardFocus = null;
        focusVisible = false;
        config.saveClickGuiState(snapshot());
    }

    public void focusLost() {
        shiftOpener = -1;
        context.focus(null);
        cancelPointer();
        keyboardFocus = null;
        focusVisible = false;
        modifiers = 0;
    }

    public void paint(GuiCanvas paint, double pointerX, double pointerY, float alpha, boolean drawHud) {
        animations.beginFrame(config.clickGuiSettings().animationsEnabled());
        layout(paint.viewport());
        removeHiddenFocus();
        mouseX = (float) pointerX;
        mouseY = (float) pointerY;
        final float progress = animations.animate(PanelSwitcher.class, editingHud, Motion.REVEAL);

        // The editor draws the live HUD during the crossfade. Keep both HUD paths below the panels.
        if (progress > 0) {
            paint.graphics().nextStratum();
            editor.draw(paint, context, mouseX, mouseY, alpha * progress, drawHud, focusVisible ? keyboardFocus : null);
        } else if (drawHud) {
            hud.draw(paint.graphics(), 1);
            paint.graphics().nextStratum();
        }
        if (progress < 1) {
            paint.opacity(alpha * (1 - progress));
            drawPanels(paint);
        }
        if (editingHud && editor.previewing()) return;

        paint.opacity(alpha);
        PanelSwitcher.draw(paint, progress, mouseX, mouseY);
    }

    public float switcherHeightPixels() {
        if (editingHud && editor.previewing()) return 0;
        return PanelSwitcher.bounds(viewport).height() * viewport.pixelScale();
    }

    private void drawPanels(GuiCanvas paint) {
        boolean overSearch = searchOpen && search.bounds().contains(mouseX, mouseY);
        boolean overTrack = horizontalTrack != null && horizontalTrack.contains(mouseX, mouseY);
        CategoryPanel target = overSearch || overTrack || !active ? null : panelAt(mouseX, mouseY);
        for (CategoryPanel panel : stack) {
            if (panel.bounds().right() <= 0 || panel.bounds().x() >= viewport.width()) {
                continue;
            }
            RowLayout hoverRow = target == panel ? panel.rowAt(mouseX, mouseY) : null;
            ControlLayout hoverControl = target == panel ? panel.controlAt(mouseX, mouseY) : null;
            paint.graphics().nextStratum();
            panel.draw(paint, context, hoverRow, hoverControl, mouseX, mouseY,
                    focusVisible ? keyboardFocus : null, !needle.isEmpty());
        }
        if (horizontalTrack != null) {
            paint.graphics().nextStratum();
            fill(paint, horizontalTrack, 0x7d05193d);
            fill(paint, horizontalThumb, 0xff607989);
        }
        if (searchOpen) {
            paint.graphics().nextStratum();
            search.clearFocused(focusVisible && keyboardFocus == CLEAR_SEARCH);
            search.draw(paint, context, active ? mouseX : -1, active ? mouseY : -1);
        }
    }

    public void mousePressed(double x, double y, int button, int modifiers, boolean opener) {
        shiftOpener = -1;
        this.modifiers = modifiers;
        pointerButton = button;
        updatePointer(x, y);
        if (button == MOUSE_BUTTON_LEFT && (!editingHud || !editor.previewing())
                && PanelSwitcher.bounds(viewport).contains(mouseX, mouseY)) {
            switchPanel(mouseX >= viewport.width() / 2);
            return;
        }
        if (editor.isDragging()) return;
        if (focus != null && focus.capturesMousePress(button)) {
            SettingControl owner = focus;
            if (dispatch(owner, () -> owner.mousePressed(context, mouseX, mouseY, button, modifiers))) {
                return;
            }
        }
        if (capture != null || panelDrag != null || scrollDrag != null) {
            return;
        }

        boolean editorOwnsOpener = ownsOpener();
        Target target = targetAt(mouseX, mouseY);
        SettingControl clicked = target.control();
        if (focus != null && (focus != clicked
                || !target.resetsSetting(button) && !focus.keepsFocusOnPress(mouseX, mouseY, button))) {
            float oldScale = viewport.pixelScale();
            context.focus(null);
            layout(currentViewport());
            float conversion = oldScale / viewport.pixelScale();
            mouseX *= conversion;
            mouseY *= conversion;
            target = targetAt(mouseX, mouseY);
            clicked = target.control();
        }
        focusVisible = false;
        if (opener && !editorOwnsOpener && (editingHud || !searchOpen) && !target.resetsPanel(button)
                && !target.resetsSetting(button)) {
            ClickGuiController.close();
            return;
        }

        if (target.overSearch()) {
            if (button == MOUSE_BUTTON_LEFT && search.clear().contains(mouseX, mouseY)) {
                pressedTarget = CLEAR_SEARCH;
            } else if (clicked != null) {
                dispatchMousePress(clicked, button, modifiers);
            }
            return;
        }
        if (target.horizontalScrollbar()) {
            if (button == MOUSE_BUTTON_LEFT) {
                startHorizontalScroll();
            }
            return;
        }

        DropdownPanel panel = target.panel();
        if (panel == null) {
            keyboardFocus = null;
            if (editingHud) {
                editor.mousePressed(mouseX, mouseY, button);
            }
            return;
        }
        RowLayout row = target.row();
        if (row != null && button == MOUSE_BUTTON_LEFT && !row.row().isToggleable()) {
            keyboardFocus = null;
            return;
        }
        if (panel instanceof CategoryPanel category) {
            raise(category);
        }
        if (target.header()) {
            pressHeader(panel, button);
        } else if (clicked != null) {
            keyboardFocus = null;
            if (target.resetsSetting(button)) {
                resetSetting(clicked);
            } else {
                dispatchMousePress(clicked, button, modifiers);
            }
        } else if (row != null) {
            pressRow(panel, row.row(), button);
        } else if (target.group() != null) {
            pressGroup(target.group(), button);
        } else if (target.verticalScrollbar() && button == MOUSE_BUTTON_LEFT) {
            startVerticalScroll(panel);
        } else {
            keyboardFocus = null;
        }
    }

    private void dispatchMousePress(SettingControl clicked, int button, int modifiers) {
        dispatch(clicked, () -> clicked.mousePressed(context, mouseX, mouseY, button, modifiers));
    }

    private void resetSetting(SettingControl control) {
        control.cancel(context);
        context.clearFocus(control);

        final Setting<?> setting = control.setting();
        if (!Objects.equals(setting.get(), setting.defaultValue())) {
            setting.reset();
            dispatch(control, context::commit);
        }
    }

    private void pressHeader(DropdownPanel panel, int button) {
        boolean chevron = panel.fold().contains(mouseX, mouseY);
        if (button == MOUSE_BUTTON_MIDDLE) {
            panel.position = null;
        } else if (button == MOUSE_BUTTON_RIGHT || button == MOUSE_BUTTON_LEFT && chevron) {
            keyboardFocus = panel;
            panel.folded = !panel.folded;
            removeHiddenFocus();
        } else if (button == MOUSE_BUTTON_LEFT) {
            keyboardFocus = null;
            panelDrag = new PanelDrag(panel, mouseX + (editingHud ? 0 : horizontalScroll) - panel.left, mouseY - panel.top);
        }
    }

    private void pressRow(DropdownPanel panel, Row row, int button) {
        if (row instanceof WidgetRow widgetRow) {
            editor.select(widgetRow);
        }
        if (button == MOUSE_BUTTON_MIDDLE && row instanceof ModuleRow module && module.keybind != null) {
            module.keybind.beginCapture(context);
        } else if (button == MOUSE_BUTTON_RIGHT && panel.canRevealSettings(row)) {
            keyboardFocus = row;
            row.expanded = !row.expanded;
            removeHiddenFocus();
        } else if (button == MOUSE_BUTTON_LEFT) {
            keyboardFocus = row;
            pressedTarget = row;
        }
    }

    private void pressGroup(GroupLayout layout, int button) {
        keyboardFocus = null;
        if (button == MOUSE_BUTTON_RIGHT || button == MOUSE_BUTTON_LEFT && layout.chevron().contains(mouseX, mouseY)) {
            final Group group = layout.group();
            keyboardFocus = group;
            group.folded = !group.folded;
            removeHiddenFocus();
        }
    }

    public void mouseReleased(double x, double y, int button, int modifiers) {
        this.modifiers = modifiers;
        updatePointer(x, y);
        if (editor.isDragging()) {
            if (button == MOUSE_BUTTON_LEFT) {
                editor.mouseReleased(mouseX, mouseY);
            }
            return;
        }
        if (capture != null && captureButton == button) {
            SettingControl owner = capture;
            dispatch(owner, () -> owner.mouseReleased(context, mouseX, mouseY, button, modifiers));
            context.releaseCapture(owner);
        } else if (focus != null && (focus.capturesMousePress(button) || button != MOUSE_BUTTON_LEFT)) {
            SettingControl owner = focus;
            dispatch(owner, () -> owner.mouseReleased(context, mouseX, mouseY, button, modifiers));
        }
        if (button != MOUSE_BUTTON_LEFT) {
            return;
        }
        panelDrag = null;
        scrollDrag = null;
        Object pressed = pressedTarget;
        pressedTarget = null;
        Target target = targetAt(mouseX, mouseY);
        if (pressed == CLEAR_SEARCH && target.overSearch() && search.clear().contains(mouseX, mouseY)) {
            clearSearch();
        } else if (pressed instanceof Row row && target.row() != null && target.row().row() == row) {
            toggle(row);
        }
    }

    public void mouseMoved(double x, double y) {
        updatePointer(x, y);
        if (editor.isDragging()) {
            editor.updateDrag(mouseX, mouseY, modifiers);
        } else if (capture != null) {
            SettingControl owner = capture;
            dispatch(owner, () -> owner.mouseDragged(context, mouseX, mouseY, captureButton, modifiers));
        } else if (panelDrag != null) {
            panelDrag.panel().dragTo(viewport, editingHud ? viewport.width() : boardWidth,
                    editingHud ? viewport.height() : boardHeight,
                    mouseX + (editingHud ? 0 : horizontalScroll) - panelDrag.offsetX(), mouseY - panelDrag.offsetY());
        } else if (scrollDrag != null) {
            moveScrollbar();
        }
    }

    public void mouseScrolled(double x, double y, double horizontal, double vertical) {
        updatePointer(x, y);
        if (editor.isDragging() || capture != null || panelDrag != null || scrollDrag != null) {
            return;
        }
        Target target = targetAt(mouseX, mouseY);
        if (target.overSearch()) {
            return;
        }
        boolean shift = InputConstants.isKeyDown(KEY_LSHIFT) || InputConstants.isKeyDown(KEY_RSHIFT);
        DropdownPanel panel = target.panel();
        SettingControl control = target.control();
        if (!shift && vertical != 0 && panel != null && !panel.folded) {
            if (control != null && dispatch(control, () -> control.mouseScrolled(context, mouseX, mouseY, vertical))) {
                return;
            }
            if (panel.maximumScroll() > 0) {
                panel.scrollBy(viewport, (float) -vertical * VERTICAL_WHEEL_STEP);
                scrollHorizontally((float) -horizontal * HORIZONTAL_WHEEL_STEP);
                return;
            }
        }
        double amount = horizontal != 0 ? horizontal : vertical;
        scrollHorizontally((float) -amount * HORIZONTAL_WHEEL_STEP);
    }

    public void keyPressed(KeyEvent event, boolean opener) {
        modifiers = event.modifiers();
        layout(currentViewport());
        removeHiddenFocus();
        final int key = event.key();
        if (!event.repeat()) {
            shiftOpener = -1;
        }
        if (composing && (key == KEY_ESCAPE || key == KEY_TAB)) {
            if (key == KEY_ESCAPE) {
                clearComposition();
            }
            return;
        }

        if (PanelSwitcher.matchesShortcut(event)) {
            if (!event.repeat()) {
                switchPanel(!editingHud);
            }
            return;
        }
        if (editor.isDragging() && (key == KEY_LSHIFT || key == KEY_RSHIFT)) {
            editor.updateDrag(mouseX, mouseY, modifiers);
            return;
        }
        // Right Shift is the default opener. Wait for release so it also works in a chord.
        if (opener && (key == KEY_LSHIFT || key == KEY_RSHIFT) && !ownsOpener()
                && (editingHud || !searchOpen)) {
            if (!editor.isDragging() && panelDrag == null && scrollDrag == null && pressedTarget == null) {
                shiftOpener = key;
            }
            return;
        }
        if (editor.isDragging()) {
            if (key == KEY_ESCAPE) {
                editor.cancelDrag();
            }
            return;
        }

        if (focus != null) {
            SettingControl owner = focus;
            if (dispatch(owner, () -> owner.keyPressed(context, event))) {
                if (owner == search) {
                    syncSearch();
                } else if (focus == owner && !(owner instanceof KeybindControl) && isNavigation(key)) {
                    revealFocusedControl();
                }
                return;
            }
        }

        if (key == KEY_ESCAPE) {
            if (capture != null || panelDrag != null || scrollDrag != null || pressedTarget != null) {
                cancelPointer();
            } else if (!editingHud && searchOpen) {
                clearSearch();
            } else {
                ClickGuiController.close();
            }
            return;
        }
        if (opener && !event.repeat() && (editingHud || !searchOpen) && !ownsOpener()
                && panelDrag == null && scrollDrag == null && pressedTarget == null) {
            ClickGuiController.close();
            return;
        }
        if (key == KEY_TAB) {
            moveKeyboardFocus(event.hasShiftDown());
        } else if (focus == null && keyboardFocus != null) {
            invokeKeyboardFocus(event);
        } else if (editingHud && focus == null) {
            editor.keyPressed(event);
        }
    }

    public void keyReleased(KeyEvent event) {
        modifiers = event.modifiers();
        if (editor.isDragging() && (event.key() == KEY_LSHIFT || event.key() == KEY_RSHIFT)) {
            editor.updateDrag(mouseX, mouseY, modifiers);
        }
        if (event.key() == shiftOpener) {
            shiftOpener = -1;
            ClickGuiController.close();
            return;
        }
        if (focus != null) {
            SettingControl owner = focus;
            dispatch(owner, () -> owner.keyReleased(context, event));
        }
    }

    public void charTyped(CharacterEvent event) {
        if (!event.isAllowedChatCharacter()) {
            return;
        }
        final String text = event.codepointAsString();
        if (focus != null) {
            final SettingControl owner = focus;
            if (dispatch(owner, () -> owner.charTyped(context, text))) {
                composing = false;
                if (owner == search) {
                    syncSearch();
                }
                return;
            }
        }
        if (editingHud || ownsOpener() || panelDrag != null || text.isBlank()) {
            return;
        }
        final boolean newSearch = !searchOpen;
        openSearch();
        if (!newSearch || !"/".equals(text)) {
            search.charTyped(context, text);
            syncSearch();
        }
    }

    public void preedit(PreeditEvent event) {
        final String text = event == null ? "" : event.fullText();
        final int caret = event == null ? 0 : event.caretPosition();
        if (text.isEmpty()) {
            composing = false;
        }
        final int selection = event != null && event.blocks().size() > 1
                ? event.blocks().get(event.focusedBlock()).length() : 0;
        if (focus != null) {
            final SettingControl owner = focus;
            if (dispatch(owner, () -> owner.preedit(context, text, caret, selection))) {
                composing = !text.isEmpty();
                return;
            }
        }
        if (!editingHud && !text.isEmpty() && !ownsOpener() && panelDrag == null) {
            openSearch();
            search.preedit(context, text, caret, selection);
            composing = true;
        }
    }

    private void switchPanel(boolean edit) {
        if (editingHud == edit) return;
        context.focus(null);
        cancelPointer();
        keyboardFocus = null;
        focusVisible = false;
        editingHud = edit;
        layout(currentViewport());
        if (!editingHud && searchOpen) {
            context.focus(search);
        }
    }

    private void clearComposition() {
        if (composing) {
            composing = false;
            if (focus != null) {
                focus.preedit(context, "", 0, 0);
            }
            ClickGuiController.clearComposition();
        }
    }

    public ImeBounds imeBounds() {
        return active && focus != null ? focus.imeBounds() : null;
    }

    private void invokeKeyboardFocus(KeyEvent event) {
        final int key = event.key();
        final boolean activation = !event.repeat() && event.isSelection();
        final boolean horizontal = key == KEY_LEFT || key == KEY_RIGHT;
        if (!activation && !horizontal) return;

        if (keyboardFocus instanceof Row row) {
            if (activation && row.isToggleable()) {
                toggle(row);
            } else if (horizontal && panelOf(row).canRevealSettings(row)) {
                row.expanded = key == KEY_RIGHT;
                focusVisible = true;
            }
        } else if (keyboardFocus == CLEAR_SEARCH && activation) {
            clearSearch();
        } else if (keyboardFocus instanceof DropdownPanel panel) {
            panel.folded = activation ? !panel.folded : key == KEY_LEFT;
            focusVisible = true;
        } else if (keyboardFocus instanceof Group group) {
            group.folded = activation ? !group.folded : key == KEY_LEFT;
            focusVisible = true;
        }
    }

    public boolean capturesInput() {
        return focus == search || ownsOpener();
    }

    private boolean ownsOpener() {
        return capture != null || focus != null
                && (focus.imeBounds() != null || focus.capturesMousePress(MOUSE_BUTTON_MIDDLE));
    }

    private DropdownPanel panelOf(Row row) {
        return row instanceof ModuleRow module ? panels.get(module.module.category()) : editor.panel;
    }

    private void toggle(Row row) {
        if (row instanceof WidgetRow widget) {
            editor.toggle(widget.widget);
            return;
        }

        final Module module = ((ModuleRow) row).module;
        try {
            modules.toggle(module);
            config.saveActiveAfterChange();
        } catch (RuntimeException failure) {
            SpectrumClient.LOGGER.error("Could not toggle module {} from ClickGUI", module.id(), failure);
            ChatFormatter.error("Could not toggle " + module.name() + ".");
        }
    }

    private void openClonePicker() {
        final List<Module> choices = modules.modules().stream().filter(modules::canClone)
                .sorted(CategoryPanel.MODULE_ORDER).toList();
        clonePanel.footer = new Dropdown<>("Search modules", choices, Module::name, Module::id, this::cloneModule);
        context.focus(clonePanel.footer);
        layout(viewport);
        clonePanel.revealFooter(viewport);
    }

    private void cloneModule(Module source) {
        final Module clone = config.cloneModule(source);
        if (searchOpen) {
            clearSearch();
        }
        refreshClones(snapshot());
        layout(viewport);
        for (final RowLayout row : clonePanel.rowLayouts()) {
            if (row.row() instanceof ModuleRow entry && entry.module == clone) {
                keyboardFocus = entry;
                focusVisible = true;
                clonePanel.reveal(viewport, row.face().y() + row.face().height() / 2);
                break;
            }
        }
    }

    private void removeClone(Module clone) {
        context.focus(null);
        modules.removeClone(clone);
        config.saveActiveAfterChange();
        refreshClones(snapshot());
        layout(viewport);
    }

    private void refreshClones(ClickGuiState state) {
        final List<Module> current = modules.modules(ModuleCategory.CLONE);
        if (clones.equals(current)) return;

        controlOwners.values().removeIf(row -> row instanceof ModuleRow entry && entry.module.isClone());
        clones = current;
        clonePanel.setModules(clones, state, this::removeClone);
        clonePanel.filter(needle);
        clonePanel.collectOwners(controlOwners);
    }

    private void moveKeyboardFocus(boolean backward) {
        List<FocusTarget> targets = new ArrayList<>();
        for (DropdownPanel panel : editingHud ? List.of(editor.panel) : panels.values()) {
            targets.add(new FocusTarget(panel, panel, panel.header().y()));
            if (!panel.folded) {
                for (RowLayout row : panel.rowLayouts()) {
                    if (row.row().isToggleable() || panel.canRevealSettings(row.row())) {
                        targets.add(new FocusTarget(panel, row.row(), row.face().y() + row.face().height() / 2));
                    }
                    if (row.row().expanded) {
                        for (GroupLayout group : row.groups()) {
                            if (!group.group().isVisible()) continue;
                            if (row.settings().overlaps(group.title())) {
                                targets.add(new FocusTarget(panel, group.group(),
                                        group.title().y() + group.title().height() / 2));
                            }
                            if (group.group().folded) continue;
                            final Rect visible = row.settings().intersect(group.body());
                            for (ControlLayout item : group.controls()) {
                                if (item.control().isVisible() && item.control().focusable()
                                        && visible.overlaps(item.bounds())) {
                                    targets.add(new FocusTarget(panel, item.control(), item.control().focusY()));
                                }
                            }
                        }
                    }
                }
                if (panel.footer != null) {
                    targets.add(new FocusTarget(panel, panel.footer, panel.footer.focusY()));
                }
            }
        }
        if (!editingHud && searchOpen) {
            targets.add(new FocusTarget(null, search, 0));
            targets.add(new FocusTarget(null, CLEAR_SEARCH, 0));
        }

        Object old = focus == null ? keyboardFocus : focus;
        int previous = -1;
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i).target() == old) {
                previous = i;
                break;
            }
        }
        int index = previous < 0 && backward ? targets.size() - 1
                : Math.floorMod(previous + (backward ? -1 : 1), targets.size());
        FocusTarget target = targets.get(index);
        if (target.target() instanceof SettingControl control) {
            context.focus(control);
            dispatch(control, () -> control.focusEntered(context, backward));
        } else {
            context.focus(null);
            keyboardFocus = target.target();
        }
        focusVisible = true;
        if (target.panel() != null) {
            bringPanelIntoView(target.panel());
            if (target.target() != target.panel()) {
                float y = focus == null ? target.y() : focus.focusY();
                target.panel().reveal(viewport, y);
            }
        }
    }

    private void revealFocusedControl() {
        final Row owner = controlOwners.get(focus);
        if (owner != null || focus == clonePanel.footer) {
            layout(currentViewport());
            final DropdownPanel panel = owner == null ? clonePanel : panelOf(owner);
            bringPanelIntoView(panel);
            panel.reveal(viewport, focus.focusY());
        }
    }

    private void bringPanelIntoView(DropdownPanel panel) {
        float right = panel.bounds().right();
        if (right > viewport.width()) {
            scrollHorizontally(right - viewport.width());
        } else if (panel.bounds().x() < 0) {
            scrollHorizontally(panel.bounds().x());
        }
    }

    private void openSearch() {
        searchOpen = true;
        context.focus(search);
        layout(currentViewport());
    }

    private void clearSearch() {
        if (focus == search) {
            context.focus(null);
        }
        searchOpen = false;
        if (keyboardFocus == CLEAR_SEARCH) {
            keyboardFocus = null;
        }
        search.query("");
        syncSearch();
    }

    private void syncSearch() {
        String next = search.query();
        if (next.equals(filteredQuery)) {
            return;
        }
        filteredQuery = next;
        String oldNeedle = needle;
        needle = TextBuffer.searchKey(next);
        if (oldNeedle.equals(needle)) {
            return;
        }
        for (CategoryPanel panel : panels.values()) {
            if (oldNeedle.isEmpty()) {
                panel.unfilteredScroll = panel.scroll;
            }
            panel.scroll = needle.isEmpty() ? panel.unfilteredScroll : 0;
            panel.filter(needle);
        }
        layout(currentViewport());
        removeHiddenFocus();
    }

    private void layout(GuiViewport view) {
        if (editingHud) {
            viewport = view;
            editor.layout(view, context);
            return;
        }
        CategoryPanel client = panels.get(ModuleCategory.CLIENT);
        double nextScalePercent = config.clickGuiSettings().scalePercent();
        boolean rescaled = viewport != null && nextScalePercent != scalePercent;
        float previousRightEdge = rescaled
                ? (client.left + viewport.snap(WIDTH) - horizontalScroll) * viewport.boardScale() : 0;
        viewport = view;
        scalePercent = nextScalePercent;
        int panelCount = panels.size();
        float rowWidth = 2 * view.snap(MARGIN) + panelCount * view.snap(WIDTH) + (panelCount - 1) * view.snap(GAP);
        boardWidth = Math.max(rowWidth, view.snap(view.width()));
        boardHeight = view.snap(view.height());
        for (CategoryPanel panel : panels.values()) {
            panel.place(view, boardWidth, boardHeight);
        }
        if (rescaled) {
            horizontalScroll = client.left + view.snap(WIDTH) - previousRightEdge / view.boardScale();
        }
        horizontalScroll = clampHorizontal(horizontalScroll);
        for (CategoryPanel panel : panels.values()) {
            panel.layout(view, horizontalScroll, context);
        }
        if (searchOpen) {
            int matches = panels.values().stream().mapToInt(panel -> panel.filteredRows.size()).sum();
            search.place(view, !needle.isEmpty(), matches);
        }
        layoutHorizontalScrollbar();
    }

    private void layoutHorizontalScrollbar() {
        float width = viewport.snap(viewport.width());
        if (width >= boardWidth) {
            horizontalTrack = horizontalThumb = null;
            return;
        }
        float thickness = Math.max(viewport.pixel(), viewport.snap(5 / viewport.boardScale()));
        float thumbWidth = Math.min(width, Math.max(viewport.snap(12), viewport.snap(width * width / boardWidth)));
        float thumbX = viewport.snap((width - thumbWidth) * horizontalScroll / (boardWidth - width));
        horizontalTrack = new Rect(0, boardHeight - thickness, width, thickness);
        horizontalThumb = new Rect(thumbX, horizontalTrack.y(), thumbWidth, thickness);
    }

    private void startHorizontalScroll() {
        float offset = horizontalThumb.contains(mouseX, mouseY)
                ? mouseX - horizontalThumb.x() : horizontalThumb.width() / 2;
        scrollDrag = new ScrollDrag(null, offset, boardWidth - horizontalTrack.width(),
                horizontalTrack.width() - horizontalThumb.width());
        moveScrollbar();
    }

    private void startVerticalScroll(DropdownPanel panel) {
        Rect thumb = panel.thumb();
        float offset = thumb.contains(mouseX, mouseY) ? mouseY - thumb.y() : thumb.height() / 2;
        scrollDrag = new ScrollDrag(panel, offset, panel.maximumScroll(),
                panel.scrollbar().height() - thumb.height());
        moveScrollbar();
    }

    private void moveScrollbar() {
        if (scrollDrag.range() <= 0) {
            return;
        }
        DropdownPanel panel = scrollDrag.panel();
        if (panel != null && panel.scrollbar() != null) {
            float position = mouseY - panel.scrollbar().y() - scrollDrag.offset();
            panel.scrollThumb(viewport, scrollFromThumb(position));
        } else if (panel == null && horizontalTrack != null) {
            horizontalScroll = clampHorizontal(scrollFromThumb(mouseX - scrollDrag.offset()));
        }
    }

    private float scrollFromThumb(float position) {
        return Math.clamp(position / scrollDrag.range(), 0, 1) * scrollDrag.maximum();
    }

    private float clampHorizontal(float scroll) {
        float maximum = boardWidth - viewport.snap(viewport.width());
        return Math.clamp(viewport.snap(scroll), 0, maximum);
    }

    private void scrollHorizontally(float amount) {
        if (editingHud) return;
        horizontalScroll = clampHorizontal(horizontalScroll + amount);
    }

    private void updatePointer(double x, double y) {
        mouseX = (float) x;
        mouseY = (float) y;
        layout(currentViewport());
        removeHiddenFocus();
    }

    private GuiViewport currentViewport() {
        return GuiViewport.of(minecraft.getWindow(), config.clickGuiSettings().scalePercent());
    }

    private Target targetAt(float x, float y) {
        if (!editingHud && searchOpen && search.bounds().contains(x, y)) {
            return new Target(null, null, null, search.clear().contains(x, y) ? null : search,
                    false, true, false, false);
        }
        if (!editingHud && horizontalTrack != null && horizontalTrack.contains(x, y)) {
            return new Target(null, null, null, null, false, false, true, false);
        }
        final DropdownPanel panel = editingHud
                ? !editor.previewing() && editor.panel.bounds().contains(x, y) ? editor.panel : null
                : panelAt(x, y);
        if (panel == null) {
            return new Target(null, null, null, null, false, false, false, false);
        }
        ControlLayout entry = panel.controlAt(x, y);
        return new Target(panel, panel.rowAt(x, y), panel.groupAt(x, y), entry == null ? null : entry.control(),
                panel.header().contains(x, y), false, false,
                panel.scrollbar() != null && panel.scrollbar().contains(x, y));
    }

    private CategoryPanel panelAt(float x, float y) {
        for (int i = stack.size() - 1; i >= 0; i--) {
            CategoryPanel panel = stack.get(i);
            if (panel.bounds().contains(x, y)) {
                return panel;
            }
        }
        return null;
    }

    private void raise(CategoryPanel panel) {
        stack.remove(panel);
        stack.add(panel);
    }

    private void removeHiddenFocus() {
        if (focus != null && !eligible(focus)) {
            SettingControl hidden = focus;
            clearComposition();
            focus = null;
            dispatch(hidden, () -> hidden.cancel(context));
            context.releaseCapture(hidden);
        }
        if (capture != null && !eligible(capture)) {
            SettingControl hidden = capture;
            capture = null;
            dispatch(hidden, () -> hidden.cancel(context));
        }
        if (keyboardFocus instanceof Group group && (!group.row.expanded || !group.isVisible())) {
            keyboardFocus = null;
        }
        final Row row = switch (keyboardFocus) {
            case Row focused -> focused;
            case Group group -> group.row;
            case null, default -> null;
        };
        if (row != null) {
            final DropdownPanel panel = panelOf(row);
            if (panel.folded || !panel.filteredRows.contains(row)) {
                keyboardFocus = null;
            }
        }
    }

    private boolean eligible(SettingControl control) {
        if (control == clonePanel.footer) {
            return !editingHud && !clonePanel.folded;
        }
        if (control == search) {
            return searchOpen;
        }
        final Row owner = controlOwners.get(control);
        if (owner == null || !control.isVisible()) return false;
        final DropdownPanel panel = panelOf(owner);
        if (panel.folded || !panel.filteredRows.contains(owner)) return false;
        // Middle-click capture uses the module row itself, even with its settings collapsed.
        if (control instanceof KeybindControl keybind && keybind.isCapturing()) return true;
        return owner.expanded && owner.hasOpenGroup(control);
    }

    private void cancelPointer() {
        editor.cancelDrag();
        if (capture != null) {
            SettingControl old = capture;
            capture = null;
            dispatch(old, () -> old.cancel(context));
        }
        panelDrag = null;
        scrollDrag = null;
        pressedTarget = null;
    }

    private ClickGuiState snapshot() {
        final EnumMap<ModuleCategory, ClickGuiState.Panel> placements = new EnumMap<>(ModuleCategory.class);
        final HashSet<String> expandedModules = new HashSet<>();
        final HashSet<String> foldedGroups = new HashSet<>();
        final HashSet<String> expandedEditors = new HashSet<>();
        final HashMap<String, ClickGuiState.ChoiceList> choices = new HashMap<>();
        for (CategoryPanel panel : panels.values()) {
            placements.put(panel.category, new ClickGuiState.Panel(panel.position, panel.folded, panel.scroll,
                    needle.isEmpty() ? panel.scroll : panel.unfilteredScroll));
            panel.snapshot(expandedModules, foldedGroups, expandedEditors, choices);
        }
        editor.panel.snapshot(expandedModules, foldedGroups, expandedEditors, choices);
        return new ClickGuiState(placements, stack.stream().map(panel -> panel.category).toList(),
                expandedModules, foldedGroups, expandedEditors, choices, horizontalScroll, searchOpen, search.query(),
                editor.panel.placement());
    }

    private boolean dispatch(SettingControl control, BooleanSupplier action) {
        return withDispatch(control, action::getAsBoolean);
    }

    private void dispatch(SettingControl control, Runnable action) {
        withDispatch(control, () -> {
            action.run();
            return null;
        });
    }

    private <T> T withDispatch(SettingControl control, Supplier<T> action) {
        SettingControl previous = dispatched;
        dispatched = control;
        try {
            return action.get();
        } finally {
            dispatched = previous;
        }
    }

    private static boolean isNavigation(int key) {
        return key == KEY_TAB || key == KEY_UP || key == KEY_DOWN || key == KEY_LEFT || key == KEY_RIGHT;
    }

    private static void fill(GuiCanvas paint, Rect bounds, int color) {
        paint.rect(bounds.x(), bounds.y(), bounds.width(), bounds.height(), color);
    }

    private final class ControlContext implements SettingControl.Context {
        @Override
        public void focus(SettingControl control) {
            if (focus == control) {
                return;
            }
            SettingControl previous = focus;
            clearComposition();
            focus = control;
            if (previous != null) {
                dispatch(previous, () -> previous.blur(this));
                if (previous == clonePanel.footer) {
                    clonePanel.footer = cloneButton;
                }
            }
            if (control != null) {
                keyboardFocus = null;
            }
        }

        @Override
        public boolean focused(SettingControl control) {
            return focus == control;
        }

        @Override
        public void capture(SettingControl control) {
            capture = control;
            captureButton = pointerButton;
        }

        @Override
        public void releaseCapture(SettingControl control) {
            if (capture == control) {
                capture = null;
            }
        }

        @Override
        public void commit() {
            final Row row = controlOwners.get(dispatched);
            if (row instanceof WidgetRow widget) {
                editor.commit(widget, dispatched.setting());
            } else if (row instanceof ModuleRow moduleRow) {
                final Module owner = moduleRow.module;
                if (owner == config.clickGuiSettings()) {
                    layout(currentViewport());
                    config.rememberClickGuiState(snapshot());
                }
                config.saveAfterSettingChange(owner, dispatched.setting());
                if (!needle.isEmpty()) {
                    panelOf(row).filter(needle);
                }
            }
        }

        @Override
        public AnimationManager animations() {
            return animations;
        }

        @Override
        public String clipboard() {
            return minecraft.keyboardHandler.getClipboard();
        }

        @Override
        public void clipboard(String text) {
            minecraft.keyboardHandler.setClipboard(text);
        }

        @Override
        public float snap(float value) {
            return viewport.snap(value);
        }

        @Override
        public float pixel() {
            return viewport.pixel();
        }
    }

    private record Target(DropdownPanel panel, RowLayout row, GroupLayout group, SettingControl control,
                          boolean header, boolean overSearch, boolean horizontalScrollbar, boolean verticalScrollbar) {
        private boolean resetsPanel(int button) {
            return header && button == MOUSE_BUTTON_MIDDLE;
        }

        private boolean resetsSetting(int button) {
            return !overSearch && control != null && control.setting() != null && button == MOUSE_BUTTON_MIDDLE;
        }
    }

    private record PanelDrag(DropdownPanel panel, float offsetX, float offsetY) {}

    private record ScrollDrag(DropdownPanel panel, float offset, float maximum, float range) {}

    private record FocusTarget(DropdownPanel panel, Object target, float y) {}
}
