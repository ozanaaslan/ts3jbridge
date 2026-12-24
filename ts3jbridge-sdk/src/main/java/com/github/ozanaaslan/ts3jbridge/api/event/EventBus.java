package com.github.ozanaaslan.ts3jbridge.api.event;

import java.util.function.Consumer;

/**
 * Publishes TeamSpeak events and module-defined events. Each module gets its
 * own view of the bus, so everything it registers is cleaned up when it is
 * disabled or reloaded.
 */
public interface EventBus {

    default <T extends Event> Subscription subscribe(Class<T> type, Consumer<? super T> handler) {
        return subscribe(type, EventPriority.NORMAL, false, handler);
    }

    <T extends Event> Subscription subscribe(Class<T> type, EventPriority priority, boolean ignoreCancelled, Consumer<? super T> handler);

    /** Registers every {@link Subscribe}-annotated method of the given object. */
    void registerListener(Object listener);

    void unregisterListener(Object listener);

    /**
     * Delivers an event to all handlers on the calling thread and returns it,
     * so the caller can inspect cancellation or other results.
     */
    <T extends Event> T post(T event);
}
