package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;

/** Someone poked you. To hide the poke, cancel the raw {@code event.sdk.ClientPokeEvent} instead. */
public final class PokedEvent extends ServerEvent {

    private final Client from;
    private final String fromName;
    private final String message;

    public PokedEvent(Server server, Client from, String fromName, String message) {
        super(server);
        this.from = from;
        this.fromName = fromName;
        this.message = message;
    }

    public Client from() {
        return from;
    }

    public String fromName() {
        return fromName;
    }

    public String message() {
        return message;
    }
}
