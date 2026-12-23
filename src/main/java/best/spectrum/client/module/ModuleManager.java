/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module;

import best.spectrum.client.SpectrumClient;
import best.spectrum.client.config.ConfigManager;
import best.spectrum.client.event.EventManager;
import best.spectrum.client.module.impl.client.ClientRegistry;
import best.spectrum.client.module.impl.combat.CombatRegistry;
import best.spectrum.client.module.impl.exploit.ExploitRegistry;
import best.spectrum.client.module.impl.misc.MiscRegistry;
import best.spectrum.client.module.impl.movement.MovementRegistry;
import best.spectrum.client.module.impl.player.PlayerRegistry;
import best.spectrum.client.module.impl.render.RenderRegistry;
import best.spectrum.client.module.input.Keybind;
import best.spectrum.client.util.ChatFormatter;
import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

public final class ModuleManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(SpectrumClient.MOD_ID);
    private static final List<ModuleCategory> CATEGORIES = List.of(ModuleCategory.values());
    private static volatile ModuleManager instance;

    private final Map<Module, Supplier<? extends Module>> factories = new HashMap<>();
    private final Map<Module, Module> activeByOriginal = new HashMap<>();
    private final Map<Module, Keybind> held = new HashMap<>();
    private List<Module> modules;
    private final Map<ModuleCategory, List<Module>> byCategory;
    private final Map<String, Module> byId;
    private final Map<Class<? extends Module>, Module> byClass;

    ModuleManager(ModuleRegistry... registries) {
        final Map<ModuleCategory, List<Module>> categoryModules = new EnumMap<>(ModuleCategory.class);
        for (final ModuleRegistry registry : registries) {
            if (categoryModules.putIfAbsent(registry.category(), registry.modules()) != null) {
                throw new IllegalArgumentException("Duplicate registry for " + registry.category());
            }
            factories.putAll(registry.factories());
        }

        final Map<String, Module> ids = new LinkedHashMap<>();
        final Map<Class<? extends Module>, Module> classes = new HashMap<>();
        for (final ModuleCategory category : CATEGORIES) {
            for (final Module module : categoryModules.getOrDefault(category, List.of())) {
                if (ids.putIfAbsent(module.id(), module) != null) {
                    throw new IllegalArgumentException("Duplicate module ID: " + module.id());
                }
                if (classes.putIfAbsent(module.getClass(), module) != null) {
                    throw new IllegalArgumentException("Duplicate module class: " + module.getClass().getName());
                }
                module.validateRegistration();
                if (module.isEnabled()) {
                    activeByOriginal.put(module, module);
                }
            }
        }
        categoryModules.forEach((category, entries) -> entries.forEach(module -> module.register(category)));
        modules = List.copyOf(ids.values());
        byCategory = categoryModules;
        byId = ids;
        byClass = Map.copyOf(classes);
    }

    public static synchronized ModuleManager registerModules() {
        if (instance == null) {
            instance = new ModuleManager(new CombatRegistry(), new MovementRegistry(), new PlayerRegistry(),
                    new RenderRegistry(), new ExploitRegistry(), new MiscRegistry(), new ClientRegistry());
        }
        return instance;
    }

    public static ModuleManager getInstance() {
        final ModuleManager current = instance;
        if (current == null) {
            throw new IllegalStateException("Module manager has not been initialized");
        }
        return current;
    }

    /** Window and screen callbacks also run before modules are registered. */
    public static void onInputLost() {
        final ModuleManager current = instance;
        if (current != null) {
            current.releaseAllKeybinds();
        }
    }

    public List<ModuleCategory> categories() {
        return CATEGORIES;
    }

    public List<Module> modules() {
        return modules;
    }

    public List<Module> modules(ModuleCategory category) {
        return byCategory.getOrDefault(category, List.of());
    }

    public Optional<Module> find(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public <M extends Module> Optional<M> find(Class<M> type) {
        return Optional.ofNullable(type.cast(byClass.get(type)));
    }

    public <M extends Module> Optional<M> active(Class<M> type) {
        return Optional.ofNullable(type.cast(activeByOriginal.get(byClass.get(type))))
                .filter(Module::isEligibleForEvents);
    }

    public boolean canClone(Module source) {
        return byId.get(source.id()) == source && factories.containsKey(source.original());
    }

    public Module createClone(Module source) {
        final Set<Integer> numbers = new HashSet<>();
        for (final Module clone : modules(ModuleCategory.CLONE)) {
            if (clone.original() == source.original()) {
                numbers.add(clone.cloneNumber());
            }
        }
        int number = 1;
        while (numbers.contains(number)) {
            number++;
        }
        return createClone(source, number);
    }

    public Module createClone(Module source, int number) {
        if (!canClone(source)) {
            throw new IllegalArgumentException("Module cannot be cloned: " + source.id());
        }
        final Module clone = factories.get(source.original()).get();
        clone.identifyClone(source.original(), number);
        return clone;
    }

    public void addClone(Module clone) {
        validateClone(clone);
        if (byId.containsKey(clone.id())) {
            throw new IllegalArgumentException("Duplicate module ID: " + clone.id());
        }
        registerClone(clone);
        refreshModules();
    }

    public void removeClone(Module clone) {
        requireRegistered(clone);
        if (!clone.isClone()) {
            throw new IllegalArgumentException("Cannot remove a built-in module: " + clone.id());
        }
        unregisterClone(clone);
        refreshModules();
    }

    public void replaceClones(List<Module> replacements) {
        final Set<String> ids = new HashSet<>();
        for (final Module clone : replacements) {
            validateClone(clone);
            final Module existing = byId.get(clone.id());
            if ((existing != null && !existing.isClone()) || !ids.add(clone.id())) {
                throw new IllegalArgumentException("Duplicate module ID: " + clone.id());
            }
        }
        try {
            modules(ModuleCategory.CLONE).forEach(this::unregisterClone);
            replacements.forEach(this::registerClone);
        } finally {
            refreshModules();
        }
    }

    private void validateClone(Module clone) {
        if (!clone.isClone() || !canClone(clone.original())) {
            throw new IllegalArgumentException("Invalid module clone: " + clone.id());
        }
        clone.validateRegistration();
    }

    private void registerClone(Module clone) {
        clone.register(ModuleCategory.CLONE);
        byId.put(clone.id(), clone);
    }

    private void unregisterClone(Module clone) {
        setEnabled(clone, false);
        EventManager.getInstance().unregister(clone);
        byId.remove(clone.id());
    }

    private void refreshModules() {
        modules = List.copyOf(byId.values());
        byCategory.put(ModuleCategory.CLONE, modules.stream().filter(Module::isClone).toList());
    }

    public void toggle(Module module) {
        setEnabledAndNotify(module, !module.isEnabled());
    }

    private void setEnabledAndNotify(Module module, boolean enabled) {
        if (module.isEnabled() == enabled) return;
        setEnabled(module, enabled);
        ChatFormatter.moduleToggle(module.name(), module.isEnabled());
    }

    public void setEnabled(Module module, boolean enabled) {
        requireRegistered(module);
        final Module original = module.original();
        if (!enabled) {
            module.setEnabled(false);
            held.remove(module);
            activeByOriginal.remove(original, module);
            return;
        }

        final Module previous = activeByOriginal.get(original);
        if (previous == module) {
            module.setEnabled(true);
            return;
        }
        if (previous != null) {
            previous.setEnabled(false);
        }
        // Reserve the family during onEnable so a nested switch hits the lifecycle guard.
        activeByOriginal.put(original, module);
        try {
            module.setEnabled(true);
            held.remove(previous);
        } catch (RuntimeException | Error failure) {
            activeByOriginal.remove(original);
            if (previous != null) {
                try {
                    setEnabled(previous, true);
                } catch (RuntimeException | Error restoreFailure) {
                    failure.addSuppressed(restoreFailure);
                }
            }
            throw failure;
        }
    }

    public void setKeybind(Module module, Keybind bind) {
        requireRegistered(module);
        if (held.containsKey(module)) {
            setEnabledAndNotify(module, false);
        }
        module.setKeybind(bind);
    }

    List<Module> keybindTargets(Keybind pressed) {
        if (!pressed.isBound()) return List.of();

        final Map<Module, Module> exact = new LinkedHashMap<>();
        final Map<Module, Module> bare = new LinkedHashMap<>();
        for (final Module module : modules) {
            if (!module.isToggleable()) continue;
            final Keybind bind = module.keybind();
            if (!bind.key().equals(pressed.key())) continue;
            final boolean exactMatch = bind.modifiers() == pressed.modifiers();
            if (!exactMatch && bind.modifiers() != 0) continue;
            final Map<Module, Module> matches = exactMatch ? exact : bare;
            matches.merge(module.original(), module, (first, next) -> next.isEnabled() ? next : first);
        }
        return List.copyOf((exact.isEmpty() ? bare : exact).values());
    }

    public void dispatchKeybind(Keybind pressed) {
        boolean toggled = false;
        for (final Module module : keybindTargets(pressed)) {
            try {
                if (module.keybindModeSetting().get() == Keybind.Mode.HOLD) {
                    setEnabledAndNotify(module, true);
                    held.put(module, module.keybind());
                } else {
                    toggle(module);
                    toggled = true;
                }
            } catch (RuntimeException | Error failure) {
                LOGGER.error("Failed to activate keybind for {}", module.id(), failure);
            }
        }
        if (toggled) {
            ConfigManager.getInstance().saveActiveAfterChange();
        }
    }

    public boolean isHeld(Module module) {
        return held.containsKey(module);
    }

    public void releaseKeybind(InputConstants.Key key, int modifiers) {
        if (held.isEmpty()) return;
        // Match the bindings that actually fired, even if the modifiers have changed since the press.
        for (final Module module : List.copyOf(held.keySet())) {
            final Keybind bind = held.get(module);
            if (bind != null && bind.releasedBy(key, modifiers)) {
                releaseHeld(module);
            }
        }
    }

    public void releaseAllKeybinds() {
        for (final Module module : List.copyOf(held.keySet())) {
            releaseHeld(module);
        }
    }

    private void releaseHeld(Module module) {
        try {
            setEnabledAndNotify(module, false);
        } catch (RuntimeException | Error failure) {
            LOGGER.error("Failed to release keybind for {}", module.id(), failure);
        }
    }

    private void requireRegistered(Module module) {
        if (byId.get(module.id()) != module) {
            throw new IllegalArgumentException("Module is not registered with this manager: " + module.id());
        }
    }
}
