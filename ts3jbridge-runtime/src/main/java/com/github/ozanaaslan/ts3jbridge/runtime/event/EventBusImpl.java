package com.github.ozanaaslan.ts3jbridge.runtime.event;

import com.github.ozanaaslan.ts3jbridge.api.event.Cancellable;
import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.HighFrequencyEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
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
                   Consumer<Event> consumer, Logger logger, long sequence, Failures failures, Slowness slowness, HandlerTime time) {

        Handler(String owner, Object key, Class<? extends Event> type, EventPriority priority, boolean ignoreCancelled,
                Consumer<Event> consumer, Logger logger, long sequence, HandlerTime time) {
            this(owner, key, type, priority, ignoreCancelled, consumer, logger, sequence, new Failures(), new Slowness(), time);
        }
    }

    /** Tells once a minute if a handler holds TeamSpeak up. Sound comes in blocks of 20 ms, so nobody may take long for one. */
    static final class Slowness {
        private static final long SOUND_NANOS = 10_000_000L;
        private static final long OTHER_NANOS = 250_000_000L;
        private static final long PERIOD_NANOS = 60_000_000_000L;
        private long told;
        private int count;
        private long longest;

        void took(Logger logger, Event event, long nanos, long now) {
            if (nanos > (event instanceof HighFrequencyEvent ? SOUND_NANOS : OTHER_NANOS)) {
                report(logger, event.eventName(), nanos, now);
            }
        }

        private synchronized void report(Logger logger, String event, long nanos, long now) {
            count++;
            longest = Math.max(longest, nanos);
            if (told == 0 || now - told >= PERIOD_NANOS) {
                logger.warn("Handler for {} was slow {} time(s), up to {} ms; TeamSpeak waits for it", event, count, longest / 1_000_000);
                told = now;
                count = 0;
                longest = 0;
            }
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
    private final Map<String, HandlerTime> times = new ConcurrentHashMap<>();
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    /** A view whose registrations all belong to {@code owner} (a module ID or "ts3jbridge"). */
    public OwnedEventBus view(String owner, Logger logger) {
        return new OwnedEventBus(this, owner, logger);
    }

    long nextSequence() {
        return sequence.incrementAndGet();
    }

    /** What the handlers of a module took since it started. */
    public HandlerTime time(String owner) {
        return times.computeIfAbsent(owner, o -> new HandlerTime());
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
        times.remove(owner);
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
            long start = System.nanoTime();
            try {
                handler.consumer().accept(event);
                long now = System.nanoTime();
                (event instanceof HighFrequencyEvent ? handler.time().sound : handler.time().events).add(now - start);
                handler.slowness().took(handler.logger(), event, now - start, now);
            } catch (Throwable t) {
                handler.time().failures.increment();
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
