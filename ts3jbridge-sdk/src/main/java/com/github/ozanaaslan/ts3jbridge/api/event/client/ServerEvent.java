package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.connection.ConnectionEvent;

/**
 * Base of the friendly events: what happened, already turned into {@link Server},
 * {@link com.github.ozanaaslan.ts3jbridge.api.client.Channel} and {@link com.github.ozanaaslan.ts3jbridge.api.client.Client} objects. The raw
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
