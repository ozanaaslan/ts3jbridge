package com.github.ozanaaslan.ts3jbridge.api.time;

import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;

/**
 * Does things later or again and again. Everything runs on one thread of the module's own, one after
 * the other, and ends with the module.
 */
public interface Timers {

    /** Runs once after some seconds. */
    Subscription after(double seconds, Runnable action);

    /** Runs every so many seconds, the first time after that time. At least 0.05 seconds. */
    Subscription every(double seconds, Runnable action);
}
