package dev.tsjava.api.event.client;

import dev.tsjava.api.client.Server;
import dev.tsjava.api.event.connection.ConnectionEvent;

/**
 * Base of the friendly events: what happened, already turned into {@link Server},
 * {@link dev.tsjava.api.client.Channel} and {@link dev.tsjava.api.client.Client} objects. The raw
 * SDK events (package {@code event.sdk}) still arrive as well; these are posted right after them.
 */
public abstract class ServerEvent extends ConnectionEvent {

    private final Server server;

    protected ServerEvent(Server server) {
        super(server.id());
        this.server = server;
    }

    public Server server() {
        return server;
    }
}
