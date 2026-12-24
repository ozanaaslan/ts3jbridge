package com.github.ozanaaslan.ts3jbridge.runtime.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.event.Cancellable;
import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscribe;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventBusImplTest {

    static class TestEvent extends Event implements Cancellable {
        boolean cancelled;

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public void setCancelled(boolean cancelled) {
            this.cancelled = cancelled;
        }
    }

    private final EventBusImpl bus = new EventBusImpl();
    private final OwnedEventBus a = bus.view("a", RuntimeLog.inMemoryForTests().logger("a"));
    private final OwnedEventBus b = bus.view("b", RuntimeLog.inMemoryForTests().logger("b"));

    @Test
    void ordersByPriorityThenRegistration() {
        List<String> calls = new ArrayList<>();
        a.subscribe(TestEvent.class, EventPriority.HIGH, false, e -> calls.add("high"));
        a.subscribe(TestEvent.class, e -> calls.add("normal1"));
        b.subscribe(Event.class, EventPriority.LOWEST, false, e -> calls.add("lowest-supertype"));
        b.subscribe(TestEvent.class, e -> calls.add("normal2"));
        bus.post(new TestEvent());
        assertEquals(List.of("lowest-supertype", "normal1", "normal2", "high"), calls);
    }

    @Test
    void ignoreCancelledSkipsAndExceptionsAreIsolated() {
        List<String> calls = new ArrayList<>();
        a.subscribe(TestEvent.class, EventPriority.LOW, false, e -> {
            e.setCancelled(true);
            throw new IllegalStateException("boom");
        });
        a.subscribe(TestEvent.class, EventPriority.NORMAL, true, e -> calls.add("skipped"));
        a.subscribe(TestEvent.class, EventPriority.MONITOR, false, e -> calls.add("monitor"));
        TestEvent event = bus.post(new TestEvent());
        assertTrue(event.isCancelled());
        assertEquals(List.of("monitor"), calls);
    }

    @Test
    void aHandlerThatAlwaysFailsDoesNotFloodTheLog() {
        List<String> lines = new ArrayList<>();
        com.github.ozanaaslan.ts3jbridge.api.log.Logger logger = (com.github.ozanaaslan.ts3jbridge.api.log.Logger) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {com.github.ozanaaslan.ts3jbridge.api.log.Logger.class}, (p, method, args) -> {
                    lines.add(args[0] + " " + java.util.Arrays.deepToString(args));
                    return null;
                });
        EventBusImpl.Failures failures = new EventBusImpl.Failures();
        long minute = 60_000_000_000L;
        for (int i = 0; i < 500; i++) {
            failures.report(logger, "Sound", new IllegalStateException("bug"), i);
        }
        assertEquals(4, lines.size(), lines.toString());
        failures.report(logger, "Sound", new IllegalStateException("bug"), minute);
        assertEquals(6, lines.size(), lines.toString());
        assertTrue(lines.get(4).contains("497"), lines.get(4));
    }

    public static class Listener {
        final List<String> calls = new ArrayList<>();

        @Subscribe(priority = EventPriority.HIGH)
        void onTest(TestEvent e) {
            calls.add("annotated");
        }
    }

    static class AudioEvent extends Event implements com.github.ozanaaslan.ts3jbridge.api.event.HighFrequencyEvent {}

    @Test
    void optInEventsOnlyReachExplicitSubscribers() {
        List<String> calls = new ArrayList<>();
        List<Boolean> gateChanges = new ArrayList<>();
        bus.addChangeListener(() -> gateChanges.add(bus.hasOptInHandler(AudioEvent.class)));
        a.subscribe(Event.class, e -> calls.add("generic"));
        assertEquals(false, bus.hasOptInHandler(AudioEvent.class));
        bus.post(new AudioEvent());
        assertEquals(List.of(), calls);

        var sub = b.subscribe(AudioEvent.class, e -> calls.add("audio"));
        assertTrue(bus.hasOptInHandler(AudioEvent.class));
        bus.post(new AudioEvent());
        assertEquals(List.of("audio"), calls);

        sub.unsubscribe();
        assertEquals(List.of(false, true, false), gateChanges);
    }

    @Test
    void annotatedListenersAndOwnerRemoval() {
        Listener listener = new Listener();
        a.registerListener(listener);
        b.subscribe(TestEvent.class, e -> listener.calls.add("b"));
        bus.post(new TestEvent());
        assertEquals(List.of("b", "annotated"), listener.calls);

        bus.removeOwner("a");
        listener.calls.clear();
        bus.post(new TestEvent());
        assertEquals(List.of("b"), listener.calls);
    }
}
