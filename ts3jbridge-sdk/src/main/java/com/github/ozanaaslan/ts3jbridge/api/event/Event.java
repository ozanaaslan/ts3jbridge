package com.github.ozanaaslan.ts3jbridge.api.event;

/**
 * Base class of every event. Modules can define and post their own events
 * by extending this class.
 */
public abstract class Event {

    /** Name used in logs and diagnostics. */
    public String eventName() {
        return getClass().getSimpleName();
    }
}
