package dev.tsjava.runtime.event;

import dev.tsjava.api.event.Cancellable;
import dev.tsjava.api.event.Event;
import dev.tsjava.api.event.EventPriority;
import dev.tsjava.api.event.HighFrequencyEvent;
import dev.tsjava.api.log.Logger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The global event bus. Modules never see it directly; each gets an
 * {@link OwnedEventBus} view, so all its handlers can be removed at once.
 *
 * <p>Events are delivered synchronously on the posting thread, to handlers
 * of the event's class and of all its supertypes, ordered by priority and
 * then registration order. A failing handler is logged and skipped.
 */
public final class EventBusImpl {

    record Handler(String owner, Object key, Class<? extends Event> type, EventPriority priority, boolean ignoreCancelled,
                   Consumer<Event> consumer, Logger logger, long sequence, Failures failures) {

        Handler(String owner, Object key, Class<? extends Event> type, EventPriority priority, boolean ignoreCancelled,
                Consumer<Event> consumer, Logger logger, long sequence) {
            this(owner, key, type, priority, ignoreCancelled, consumer, logger, sequence, new Failures());
        }
    }

    /** Keeps a handler that fails every time (sound arrives 50 times a second) from flooding the log. */
    static final class Failures {
        private static final int SHOWN = 3;
        private static final long PERIOD_NANOS = 60_000_000_000L;
        private long periodStart;
        private int count;

        synchronized void report(Logger logger, String event, Throwable cause, long now) {
            if (count == 0 || now - periodStart >= PERIOD_NANOS) {
                if (count > SHOWN) {
                    logger.error("Handler for {} failed {} more times", event, count - SHOWN);
                }
                periodStart = now;
                count = 0;
            }
            count++;
            if (count <= SHOWN) {
                logger.error("Handler for {} threw an exception", event, cause);
            } else if (count == SHOWN + 1) {
                logger.error("Handler for {} keeps failing; its errors are only counted for the next minute", event);
            }
        }
    }

    private static final Comparator<Handler> ORDER =
            Comparator.comparing(Handler::priority).thenComparingLong(Handler::sequence);

    private final List<Handler> handlers = new CopyOnWriteArrayList<>();
    private final Map<Class<?>, List<Handler>> resolved = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    /** A view whose registrations all belong to {@code owner} (a module ID or "tsjava"). */
    public OwnedEventBus view(String owner, Logger logger) {
        return new OwnedEventBus(this, owner, logger);
    }

    long nextSequence() {
        return sequence.incrementAndGet();
    }

    void add(Handler handler) {
        handlers.add(handler);
        resolved.clear();
        changed();
    }

    void remove(String owner, Object key) {
        if (handlers.removeIf(h -> h.owner().equals(owner) && h.key() == key)) {
            resolved.clear();
            changed();
        }
    }

    /** Removes every handler registered through views of this owner. */
    public void removeOwner(String owner) {
        if (handlers.removeIf(h -> h.owner().equals(owner))) {
            resolved.clear();
            changed();
        }
    }

    /** Called after handlers were added or removed (used to switch opt-in native callbacks). */
    public void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    private void changed() {
        for (Runnable r : changeListeners) {
            r.run();
        }
    }

    /**
     * Whether a handler explicitly subscribed to an opt-in event type: its
     * declared type is a {@link HighFrequencyEvent} the event is an instance of.
     */
    public boolean hasOptInHandler(Class<? extends Event> eventClass) {
        for (Handler h : handlers) {
            if (HighFrequencyEvent.class.isAssignableFrom(h.type()) && h.type().isAssignableFrom(eventClass)) {
                return true;
            }
        }
        return false;
    }

    public int handlerCount(String owner) {
        return (int) handlers.stream().filter(h -> h.owner().equals(owner)).count();
    }

    public <T extends Event> T post(T event) {
        List<Handler> targets = resolved.computeIfAbsent(event.getClass(), this::resolve);
        for (Handler handler : targets) {
            if (handler.ignoreCancelled() && event instanceof Cancellable c && c.isCancelled()) {
                continue;
            }
            try {
                handler.consumer().accept(event);
            } catch (Throwable t) {
                Throwable cause = t instanceof HandlerInvocationException h ? h.getCause() : t;
                handler.failures().report(handler.logger(), event.eventName(), cause, System.nanoTime());
            }
        }
        return event;
    }

    private List<Handler> resolve(Class<?> eventClass) {
        boolean optIn = HighFrequencyEvent.class.isAssignableFrom(eventClass);
        List<Handler> list = new ArrayList<>();
        for (Handler h : handlers) {
            if (h.type().isAssignableFrom(eventClass) && (!optIn || HighFrequencyEvent.class.isAssignableFrom(h.type()))) {
                list.add(h);
            }
        }
        list.sort(ORDER);
        return List.copyOf(list);
    }
}
