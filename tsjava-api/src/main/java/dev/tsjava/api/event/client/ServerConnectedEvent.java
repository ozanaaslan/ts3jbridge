package dev.tsjava.api.event.client;

import dev.tsjava.api.client.Server;

/** A server tab finished connecting: channels and clients are now known. */
public final class ServerConnectedEvent extends ServerEvent {

    public ServerConnectedEvent(Server server) {
        super(server);
    }
}
