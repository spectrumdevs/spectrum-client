/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.module;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

public abstract class ModuleRegistry {
    private final ModuleCategory category;
    private final List<Module> modules = new ArrayList<>();
    private final Map<Module, Supplier<? extends Module>> factories = new HashMap<>();

    protected ModuleRegistry(ModuleCategory category) {
        this.category = Objects.requireNonNull(category);
    }

    protected final void register(Module module) {
        modules.add(Objects.requireNonNull(module));
    }

    protected final void register(Supplier<? extends Module> factory) {
        final Module module = factory.get();
        register(module);
        factories.put(module, factory);
    }

    final Map<Module, Supplier<? extends Module>> factories() {
        return Map.copyOf(factories);
    }

    final ModuleCategory category() {
        return category;
    }

    final List<Module> modules() {
        return List.copyOf(modules);
    }
}
