package com.github.ozanaaslan.ts3jbridge.api.event;

/**
 * Marks opt-in events (audio processing, client log lines). They are fired
 * only while some handler is subscribed to that exact event type, and never
 * delivered to handlers of general types like {@link Event}.
 */
public interface HighFrequencyEvent {}
