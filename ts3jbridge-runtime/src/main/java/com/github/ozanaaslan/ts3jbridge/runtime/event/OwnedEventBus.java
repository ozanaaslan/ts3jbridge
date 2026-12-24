package com.github.ozanaaslan.ts3jbridge.runtime.event;

import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscribe;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;
import java.util.function.Consumer;

/** The event bus as seen by one owner (module). */
public final class OwnedEventBus implements EventBus {

    private final EventBusImpl bus;
    private final String owner;
    private final Logger logger;

    OwnedEventBus(EventBusImpl bus, String owner, Logger logger) {
        this.bus = bus;
        this.owner = owner;
        this.logger = logger;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Event> Subscription subscribe(Class<T> type, EventPriority priority, boolean ignoreCancelled,
                                                    Consumer<? super T> handler) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(handler, "handler");
        Object key = new Object();
        bus.add(new EventBusImpl.Handler(owner, key, type, priority, ignoreCancelled, e -> ((Consumer<Event>) handler).accept(e), logger,
                bus.nextSequence(), bus.time(owner)));
        return () -> bus.remove(owner, key);
    }

    @Override
    public void registerListener(Object listener) {
        Objects.requireNonNull(listener, "listener");
        int count = 0;
        for (Class<?> c = listener.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                Subscribe annotation = method.getAnnotation(Subscribe.class);
                if (annotation == null) {
                    continue;
                }
                bus.add(new EventBusImpl.Handler(owner, listener, eventType(method), annotation.priority(), annotation.ignoreCancelled(),
                        invoker(method, listener), logger, bus.nextSequence(), bus.time(owner)));
                count++;
            }
        }
        if (count == 0) {
            logger.warn("{} has no @Subscribe methods", listener.getClass().getName());
        }
    }

    @Override
    public void unregisterListener(Object listener) {
        bus.remove(owner, listener);
    }

    @Override
    public <T extends Event> T post(T event) {
        return bus.post(Objects.requireNonNull(event, "event"));
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Event> eventType(Method method) {
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 1 || !Event.class.isAssignableFrom(params[0]) || Modifier.isStatic(method.getModifiers())) {
            throw new IllegalArgumentException("@Subscribe method " + method + " must be an instance method with exactly one Event parameter");
        }
        return (Class<? extends Event>) params[0];
    }

    private static Consumer<Event> invoker(Method method, Object listener) {
        try {
            method.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(method).bindTo(listener);
            return event -> {
                try {
                    handle.invoke(event);
                } catch (Throwable t) {
                    throw new HandlerInvocationException(t);
                }
            };
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalArgumentException("Cannot access @Subscribe method " + method, e);
        }
    }
}
