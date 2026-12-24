package com.github.ozanaaslan.ts3jbridge.api.event;

/** Handlers run from LOWEST to MONITOR. MONITOR handlers should only observe, never modify. */
public enum EventPriority {
    LOWEST,
    LOW,
    NORMAL,
    HIGH,
    HIGHEST,
    MONITOR
}
