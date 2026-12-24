package com.github.ozanaaslan.ts3jbridge.api.event;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method of a listener object as an event handler. The method must
 * take exactly one parameter: the event type it handles (subclasses are
 * delivered too). Register the object with {@link EventBus#registerListener}.
 *
 * <pre>{@code
 * @Subscribe
 * public void onConnect(ConnectStatusChangeEvent event) { ... }
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Subscribe {

    EventPriority priority() default EventPriority.NORMAL;

    /** If true, the handler is skipped for events another handler already cancelled. */
    boolean ignoreCancelled() default false;
}
