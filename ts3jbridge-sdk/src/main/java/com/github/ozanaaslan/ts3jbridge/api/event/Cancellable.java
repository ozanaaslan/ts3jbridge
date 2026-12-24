package com.github.ozanaaslan.ts3jbridge.api.event;

/**
 * An event whose default action can be prevented, e.g. hiding an incoming
 * text message or poke. Cancellation only has an effect if the handler runs
 * synchronously on the TeamSpeak thread that fired the event.
 */
public interface Cancellable {

    boolean isCancelled();

    void setCancelled(boolean cancelled);
}
