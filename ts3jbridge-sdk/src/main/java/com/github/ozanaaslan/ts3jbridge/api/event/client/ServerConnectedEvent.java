package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Server;

/** A server tab finished connecting: channels and clients are now known. */
public final class ServerConnectedEvent extends ServerEvent {

    public ServerConnectedEvent(Server server) {
        super(server);
    }
}
