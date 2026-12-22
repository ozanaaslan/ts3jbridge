package dev.tsjava.api.event.client;

import dev.tsjava.api.client.Client;
import dev.tsjava.api.client.Server;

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
