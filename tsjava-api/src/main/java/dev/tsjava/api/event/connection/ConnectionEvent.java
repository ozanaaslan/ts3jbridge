package dev.tsjava.api.event.connection;

import dev.tsjava.api.event.Event;

/** An event that belongs to one server connection (server tab) of the client. */
public abstract class ConnectionEvent extends Event {

    private final long connectionId;

    protected ConnectionEvent(long connectionId) {
        this.connectionId = connectionId;
    }

    /** The server connection handler ID (one per server tab). */
    public long connectionId() {
        return connectionId;
    }
}
