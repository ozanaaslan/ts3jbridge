package com.github.ozanaaslan.ts3jbridge.api.event;

/** Handle for a registered handler. All handlers of a module are removed automatically when it is disabled. */
@FunctionalInterface
public interface Subscription {

    void unsubscribe();
}
