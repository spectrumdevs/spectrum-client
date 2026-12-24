/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.ui.clickgui.screen;

import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.mixin.TextInputManagerAccessor;
import best.spectrum.client.module.input.BindCapture;
import best.spectrum.client.module.input.ModuleInput;
import best.spectrum.client.ui.clickgui.ClickGuiOverlay;
import best.spectrum.client.ui.component.SettingControl.ImeBounds;
import best.spectrum.client.util.animation.AnimationManager;
import best.spectrum.client.util.render.GuiCanvas;
import best.spectrum.client.util.render.GuiViewport;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.TextInputManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.realmsclient.gui.screens.RealmsLongRunningMcoTaskScreen;
import net.minecraft.client.InputType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.gui.screens.worldselection.FileFixerProgressScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import org.lwjgl.sdl.SDLKeyboard;

import java.util.HashSet;
import java.util.PrimitiveIterator.OfInt;
import java.util.Set;

import static best.spectrum.client.util.animation.AnimationManager.Motion.OVERLAY;
import static com.mojang.blaze3d.platform.InputConstants.PRESS;
import static com.mojang.blaze3d.platform.InputConstants.RELEASE;

public final class ClickGuiController {
    public static final String OPEN_KEY_NAME = "key.spectrum.open_clickgui";

    private static final int NO_TEXT_KEY = -1;
    // Keep ownership of a press through its release, including after the overlay closes.
    private static final Set<Integer> consumedKeys = new HashSet<>();
    private static final Set<Integer> consumedButtons = new HashSet<>();
    private static final Set<Integer> openerKeys = new HashSet<>();
    private static int blockedTextKey = NO_TEXT_KEY;
    private static BaseGesture baseGesture;
    private static Session session;
    private static ClickGuiOverlay overlay;

    private ClickGuiController() {
    }

    public static boolean isActive() {
        return session != null;
    }

    public static boolean capturesInput() {
        return session != null && (session.isClosing() || overlay.capturesInput());
    }

    public static float switcherHeightPixels() {
        return isActive() ? overlay.switcherHeightPixels() : 0;
    }

    /** Let the compositor draw the live HUD and the editor preview in a single pass. */
    public static boolean deferHud() {
        if (session == null) return false;
        session.drawHud = true;
        return true;
    }

    public static double baseMouseX(double liveX, Window window) {
        return session == null ? liveX : session.baseMouseX * window.getGuiScaledWidth();
    }

    public static double baseMouseY(double liveY, Window window) {
        return session == null ? liveY : session.baseMouseY * window.getGuiScaledHeight();
    }

    public static double scalePercent() {
        return ConfigManager.getInstance().clickGuiSettings().scalePercent();
    }

    public static void paint(GuiCanvas paint) {
        Session current = session;
        if (current == null) {
            return;
        }
        float alpha = current.alpha();
        Point mouse = current.pointer();
        final boolean drawHud = current.drawHud;
        current.drawHud = false;
        overlay.paint(paint, mouse.x(), mouse.y(), alpha, drawHud);
        current.updateImeArea(paint.viewport());
    }

    public static void close() {
        Session current = session;
        if (current == null || current.isClosing()) {
            return;
        }
        current.beginClose();
        if (!animationsEnabled()) {
            finish(current);
        }
    }

    public static void shutdown() {
        if (session != null) {
            session.beginClose();
            session = null;
        }
    }

    public static void update(Minecraft minecraft) {
        checkBaseGestureContext(minecraft);
        Session current = session;
        if (current == null) {
            return;
        }
        Screen screen = minecraft.gui.screen();
        if (minecraft.level != current.level || isTransition(minecraft, screen)) {
            finish(current);
            return;
        }
        if (current.isClosing() && (!animationsEnabled()
                || System.nanoTime() - current.closingAt >= OVERLAY.durationNanos())) {
            finish(current);
            return;
        }

        // A server or mod may replace the base screen while the modal is open.
        if (screen == null && isBareGameplay(minecraft)) {
            minecraft.gui.setScreen(new ClickGuiScreen());
        }
        minecraft.mouseHandler.onInputTypeChanged(InputType.MOUSE);
        current.takeTextInput();
    }

    public static void focusLost() {
        resetBaseGesture();
        blockedTextKey = NO_TEXT_KEY;
        if (session != null) {
            session.keyPresses.clear();
            session.buttonPresses.clear();
            clearComposition();
            overlay.focusLost();
        }
    }

    public static void clearComposition() {
        if (session != null) {
            SDLKeyboard.SDL_ClearComposition(session.minecraft.getWindow().handle());
        }
    }

    public static boolean key(Minecraft minecraft, int action, KeyEvent event) {
        update(minecraft);
        int key = event.key();
        if (action == RELEASE) {
            if (blockedTextKey == key) {
                blockedTextKey = NO_TEXT_KEY;
            }
            openerKeys.remove(key);
            boolean consumed = consumedKeys.remove(key);
            if (session != null) {
                if (!consumed) {
                    // Release a key that was already down on the base screen without dispatching callbacks to it.
                    KeyMapping.set(InputConstants.getKey(event), false);
                }
                if (session.keyPresses.remove(key) && acceptsInput(minecraft)) {
                    overlay.keyReleased(event);
                }
                return true;
            }
            return consumed;
        }

        boolean pressed = action == PRESS && !event.repeat();
        if (pressed) {
            openerKeys.remove(key);
            consumedKeys.remove(key);
        }
        blockedTextKey = NO_TEXT_KEY;
        if (openerKeys.contains(key) || !pressed && session == null && consumedKeys.contains(key)) {
            blockTextFrom(event);
            return true;
        }

        KeyMapping mapping = KeyMapping.get(OPEN_KEY_NAME);
        boolean opener = pressed && mapping != null && !mapping.isUnbound() && mapping.matches(event);
        if (session == null) {
            if (!opener || !mayOpen(minecraft)) {
                return false;
            }
            requestOpen(minecraft);
            consumedKeys.add(key);
            openerKeys.add(key);
            blockTextFrom(event);
            return true;
        }

        Session current = session;
        if (pressed) {
            consumedKeys.add(key);
        }
        if (opener && current.isClosing() && mayReopen(minecraft)) {
            current.reopen();
            openerKeys.add(key);
            blockTextFrom(event);
            return true;
        }
        if (!acceptsInput(minecraft) || (!pressed && !current.keyPresses.contains(key))) {
            blockTextFrom(event);
            return true;
        }
        if (pressed) {
            current.keyPresses.add(key);
        }
        if (pressed || key != InputConstants.KEY_ESCAPE) {
            overlay.keyPressed(event, opener);
        }
        if (opener && (session != current || current.isClosing())) {
            openerKeys.add(key);
            blockTextFrom(event);
        }
        return true;
    }

    public static boolean mouseButton(Minecraft minecraft, int action, MouseButtonInfo event) {
        update(minecraft);
        int button = event.button();
        if (action == RELEASE) {
            boolean consumed = consumedButtons.remove(button);
            if (session != null) {
                if (session.buttonPresses.remove(button) && acceptsInput(minecraft)) {
                    Point mouse = session.pointer();
                    overlay.mouseReleased(mouse.x(), mouse.y(), button, event.modifiers());
                }
                return true;
            }
            return consumed;
        }

        consumedButtons.remove(button);
        KeyMapping mapping = KeyMapping.get(OPEN_KEY_NAME);
        boolean opener = mapping != null && !mapping.isUnbound()
                && mapping.matches(InputConstants.Type.MOUSE.getOrCreate(button));
        if (session == null) {
            if (action == PRESS && opener && mayOpen(minecraft)) {
                requestOpen(minecraft);
                consumedButtons.add(button);
                return true;
            }
            return false;
        }

        if (action == PRESS) {
            consumedButtons.add(button);
            boolean modalOpener = opener && !event.isLeftMouse() && !event.isRightMouse();
            if (modalOpener && session.isClosing() && mayReopen(minecraft)) {
                session.reopen();
            } else if (acceptsInput(minecraft)) {
                session.buttonPresses.add(button);
                Point mouse = session.pointer();
                overlay.mousePressed(mouse.x(), mouse.y(), button, event.modifiers(), modalOpener);
            }
        }
        return true;
    }

    public static void trackBaseMousePress(Minecraft minecraft, int button) {
        Screen screen = minecraft.gui.screen();
        if (!minecraft.isWindowActive() || isTransition(minecraft, screen)) {
            return;
        }
        if (baseGesture == null) {
            baseGesture = new BaseGesture(screen, minecraft.level);
        }
        baseGesture.buttons.add(button);
    }

    public static void afterBaseMouseRelease(Minecraft minecraft, int button) {
        // Vanilla's release handler may have changed the screen or started loading.
        checkBaseGestureContext(minecraft);
        BaseGesture gesture = baseGesture;
        if (gesture == null || !gesture.buttons.remove(button) || !gesture.buttons.isEmpty()) {
            return;
        }
        resetBaseGesture();
        if (gesture.openRequested && mayOpen(minecraft)) {
            open(minecraft);
        }
    }

    public static void checkBaseGestureContext(Minecraft minecraft) {
        if (baseGesture == null) {
            return;
        }
        Screen screen = minecraft.gui.screen();
        if (screen != baseGesture.screen || minecraft.level != baseGesture.level
                || !minecraft.isWindowActive() || isTransition(minecraft, screen)) {
            resetBaseGesture();
        }
    }

    public static void resetBaseGesture() {
        baseGesture = null;
    }

    public static void mouseMoved(Minecraft minecraft, double rawX, double rawY) {
        if (acceptsInput(minecraft)) {
            Window window = minecraft.getWindow();
            Point mouse = session.designPoint(MouseHandler.getScaledXPos(window, rawX),
                    MouseHandler.getScaledYPos(window, rawY));
            overlay.mouseMoved(mouse.x(), mouse.y());
        }
    }

    public static boolean mouseScrolled(Minecraft minecraft, double horizontal, double vertical) {
        update(minecraft);
        if (session == null) {
            return false;
        }
        if (acceptsInput(minecraft)) {
            Point mouse = session.pointer();
            overlay.mouseScrolled(mouse.x(), mouse.y(), horizontal, vertical);
        }
        return true;
    }

    public static boolean textInput(Minecraft minecraft, String text) {
        if (blockedTextKey != NO_TEXT_KEY) {
            blockedTextKey = NO_TEXT_KEY;
            return true;
        }
        if (session == null) {
            return false;
        }
        if (acceptsInput(minecraft)) {
            overlay.preedit(null);
            final OfInt codepoints = text.codePoints().iterator();
            while (acceptsInput(minecraft) && codepoints.hasNext()) {
                overlay.charTyped(new CharacterEvent(codepoints.nextInt()));
            }
        }
        return true;
    }

    public static boolean charTyped(Minecraft minecraft, CharacterEvent event) {
        if (blockedTextKey != NO_TEXT_KEY) {
            blockedTextKey = NO_TEXT_KEY;
            return true;
        }
        if (session == null) {
            return false;
        }
        if (acceptsInput(minecraft)) {
            overlay.charTyped(event);
        }
        return true;
    }

    public static boolean preedit(Minecraft minecraft, PreeditEvent event) {
        if (session == null) {
            return blockedTextKey != NO_TEXT_KEY;
        }
        if (blockedTextKey == NO_TEXT_KEY && acceptsInput(minecraft)) {
            overlay.preedit(event);
        }
        return true;
    }

    private static boolean acceptsInput(Minecraft minecraft) {
        return session != null && !session.isClosing() && minecraft.isWindowActive();
    }

    private static boolean mayOpen(Minecraft minecraft) {
        Screen screen = minecraft.gui.screen();
        if (!minecraft.isWindowActive() || isTransition(minecraft, screen) || BindCapture.isActive()
                || screen instanceof KeyBindsScreen controls && controls.selectedKey != null) {
            return false;
        }
        return isBareGameplay(minecraft)
                || screen != null && ConfigManager.getInstance().clickGuiSettings().openAnywhere();
    }

    private static boolean mayReopen(Minecraft minecraft) {
        return minecraft.isWindowActive() && (minecraft.gui.screen() instanceof ClickGuiScreen || mayOpen(minecraft));
    }

    private static boolean isBareGameplay(Minecraft minecraft) {
        return ModuleInput.isGameplayInput(minecraft, minecraft.getWindow().handle())
                && minecraft.player.containerMenu == minecraft.player.inventoryMenu;
    }

    private static boolean isTransition(Minecraft minecraft, Screen screen) {
        return !minecraft.isGameLoadFinished() || minecraft.gui.overlay() != null
                || screen instanceof ConnectScreen || screen instanceof LevelLoadingScreen
                || screen instanceof ProgressScreen || screen instanceof GenericMessageScreen
                || screen instanceof ServerReconfigScreen || screen instanceof FileFixerProgressScreen
                || screen instanceof RealmsLongRunningMcoTaskScreen;
    }

    private static void requestOpen(Minecraft minecraft) {
        if (baseGesture == null) {
            open(minecraft);
        } else {
            // Let an existing vanilla gesture finish on the screen that received its press.
            baseGesture.openRequested = true;
        }
    }

    private static void open(Minecraft minecraft) {
        minecraft.keyboardHandler.textEditing(minecraft.getWindow().handle(), null);
        if (overlay == null) {
            overlay = new ClickGuiOverlay(minecraft);
        }
        Session current = new Session(minecraft);
        session = current;
        current.alpha();
        update(minecraft);
        overlay.opened();
    }

    private static void finish(Session current) {
        current.beginClose();
        session = null;
        Minecraft minecraft = current.minecraft;
        current.releaseTextInput();
        if (minecraft.gui.screen() instanceof ClickGuiScreen && minecraft.level != null
                && minecraft.player != null && minecraft.gui.canInterruptScreen()) {
            minecraft.gui.setScreen(null);
            for (int key : consumedKeys) {
                KeyMapping.set(InputConstants.Type.KEYBOARD.getOrCreate(key), false);
            }
        }
        minecraft.mouseHandler.onInputTypeChanged(minecraft.getLastInputType());
        minecraft.mouseHandler.resetInputTypeAnchor();
    }

    private static boolean animationsEnabled() {
        return ConfigManager.getInstance().clickGuiSettings().animationsEnabled();
    }

    private static void blockTextFrom(KeyEvent event) {
        int codepoint = event.keycode();
        int key = event.key();
        if (codepoint >= 32 && codepoint <= Character.MAX_CODE_POINT && codepoint != 127
                || (key >= InputConstants.KEY_ADD && key <= InputConstants.KEY_NUMPAD0
                    && key != InputConstants.KEY_NUMPADENTER)
                || key == InputConstants.KEY_NUMPADEQUALS || key == InputConstants.KEY_NUMPADCOMMA
                || key == InputConstants.KEY_MULTIPLY) {
            blockedTextKey = key;
        }
    }

    private record Point(double x, double y) {
    }

    private static final class BaseGesture {
        final Screen screen;
        final ClientLevel level;
        final Set<Integer> buttons = new HashSet<>();
        boolean openRequested;

        BaseGesture(Screen screen, ClientLevel level) {
            this.screen = screen;
            this.level = level;
        }
    }

    private static final class Session {
        final Minecraft minecraft;
        final ClientLevel level;
        final Set<Integer> keyPresses = new HashSet<>();
        final Set<Integer> buttonPresses = new HashSet<>();
        final double baseMouseX;
        final double baseMouseY;
        private final AnimationManager animations = new AnimationManager();
        private boolean drawHud;
        private boolean closing;
        private long closingAt;
        private Screen baseTextScreen;
        private Object baseTextOwner;

        Session(Minecraft minecraft) {
            this.minecraft = minecraft;
            this.level = minecraft.level;
            Window window = minecraft.getWindow();
            this.baseMouseX = minecraft.mouseHandler.getScaledXPos(window) / Math.max(1, window.getGuiScaledWidth());
            this.baseMouseY = minecraft.mouseHandler.getScaledYPos(window) / Math.max(1, window.getGuiScaledHeight());
        }

        boolean isClosing() {
            return closing;
        }

        void beginClose() {
            if (closing) {
                return;
            }
            closing = true;
            closingAt = System.nanoTime();
            alpha();
            overlay.closing();
        }

        void reopen() {
            closing = false;
            keyPresses.clear();
            buttonPresses.clear();
            alpha();
            overlay.opened();
        }

        float alpha() {
            animations.beginFrame(animationsEnabled());
            return animations.animate(OVERLAY, !closing, OVERLAY, 0f);
        }

        Point pointer() {
            Window window = minecraft.getWindow();
            return designPoint(minecraft.mouseHandler.getScaledXPos(window),
                    minecraft.mouseHandler.getScaledYPos(window));
        }

        Point designPoint(double x, double y) {
            GuiViewport viewport = GuiViewport.of(minecraft.getWindow(), scalePercent());
            return new Point(viewport.designX(x), viewport.designY(y));
        }

        void takeTextInput() {
            TextInputManager textInput = minecraft.textInputManager();
            Object owner = ((TextInputManagerAccessor) textInput).spectrum$getTextInputOwner();
            if (owner == this) {
                return;
            }
            baseTextScreen = minecraft.gui.screen();
            baseTextOwner = owner;
            textInput.stopTextInput();
            textInput.startTextInput(this);
        }

        void releaseTextInput() {
            TextInputManager textInput = minecraft.textInputManager();
            if (((TextInputManagerAccessor) textInput).spectrum$getTextInputOwner() != this) {
                return;
            }
            textInput.stopTextInput(this);
            Screen screen = minecraft.gui.screen();
            if (screen != null && screen == baseTextScreen && baseTextOwner != null) {
                ComponentPath path = screen.getCurrentFocusPath();
                if (baseTextOwner == screen || path != null && path.leafComponent() == baseTextOwner) {
                    textInput.startTextInput(baseTextOwner);
                }
            }
        }

        void updateImeArea(GuiViewport viewport) {
            final ImeBounds bounds = overlay.imeBounds();
            if (bounds != null) {
                double guiScale = viewport.pixelScale() / minecraft.getWindow().getGuiScale();
                minecraft.textInputManager().setTextInputArea(
                        (int) Math.round(bounds.x() * guiScale),
                        (int) Math.round(bounds.y() * guiScale),
                        (int) Math.round((bounds.x() + bounds.width()) * guiScale),
                        (int) Math.round((bounds.y() + bounds.height()) * guiScale));
            }
        }
    }
}
