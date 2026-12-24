package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;

/** Someone connected to the server (into a channel you can see). */
public final class ClientJoinedEvent extends ServerEvent {

    private final Client client;
    private final Channel channel;

    public ClientJoinedEvent(Client client, Channel channel) {
        super(client.server());
        this.client = client;
        this.channel = channel;
    }

    public Client client() {
        return client;
    }

    public Channel channel() {
        return channel;
    }
}
