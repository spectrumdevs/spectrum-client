/*
 * Copyright (c) 2026 Spectrum Development
 *
 * Licensed under CC BY-NC-SA 4.0. See LICENSE for details.
 * SPDX-License-Identifier: CC-BY-NC-SA-4.0
 */

package best.spectrum.client.event;

import best.spectrum.client.module.Module;
import best.spectrum.client.module.ModuleCategory;
import best.spectrum.client.module.ModuleManager;
import best.spectrum.client.module.ModuleRegistry;
import best.spectrum.client.module.TestModules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventManagerTest {
    private final EventManager events = EventManager.getInstance();
    private final List<Object> listeners = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();

    private void register(Object listener) {
        listeners.add(listener);
        events.register(listener);
    }

    @AfterEach
    void unregister() {
        listeners.forEach(events::unregister);
    }

    @Test
    void phasesAreOrderedAndNormalListenersKeepRegistrationOrder() {
        register(new Listener(event -> calls.add("first")));
        register(new Object() {
            @Subscribe(phase = EventPhase.LATE)
            void adjust(Pulse event) {
                calls.add("late");
            }

            @Subscribe(phase = EventPhase.EARLY)
            void cleanUp(Pulse event) {
                calls.add("early");
            }
        });
        register(new Listener(event -> calls.add("second")));

        events.post(new Pulse());
        assertEquals(List.of("early", "first", "second", "late"), calls);
    }

    @Test
    void cancellationStopsDispatchIncludingLaterPhases() {
        register(new Listener(Pulse::cancel));
        register(new Listener(event -> calls.add("normal")));
        register(new Object() {
            @Subscribe(phase = EventPhase.LATE)
            void adjust(Pulse event) {
                calls.add("late");
            }
        });

        final Pulse event = new Pulse();
        events.post(event);
        assertTrue(event.isCancelled());
        assertTrue(calls.isEmpty());
    }

    @Test
    void removalIsImmediateButNewRegistrationsWaitForTheNextDispatch() {
        final Listener removed = new Listener(event -> calls.add("removed"));
        final Listener added = new Listener(event -> calls.add("added"));
        register(new Listener(event -> {
            calls.add("first");
            events.unregister(removed);
            register(added);
        }));
        register(removed);

        events.post(new Pulse());
        assertEquals(List.of("first"), calls);
        events.post(new Pulse());
        assertEquals(List.of("first", "first", "added"), calls);
    }

    @Test
    void modulesOnlyReceiveEventsBetweenCompletedEnableAndDisable() {
        final Probe probe = new Probe();
        final ModuleManager modules = TestModules.create(new ModuleRegistry(ModuleCategory.MISC) {
            {
                register(probe);
            }
        });
        listeners.add(probe);

        events.post(new Pulse());
        modules.setEnabled(probe, true);
        events.post(new Pulse());
        modules.setEnabled(probe, false);
        events.post(new Pulse());
        assertEquals(List.of("enabled"), calls);
    }

    private record Listener(Consumer<Pulse> callback) {
        @Subscribe
        void receive(Pulse event) {
            callback.accept(event);
        }
    }

    private final class Probe extends Module {
        private Probe() {
            super("Probe", "Publishes events during lifecycle transitions");
        }

        @Override
        protected void onEnable() {
            events.post(new Pulse());
        }

        @Override
        protected void onDisable() {
            events.post(new Pulse());
        }

        @Subscribe
        void receive(Pulse event) {
            calls.add("enabled");
        }
    }

    private static final class Pulse implements ICancellable {
        private boolean cancelled;

        @Override
        public void cancel() {
            cancelled = true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }
    }
}
