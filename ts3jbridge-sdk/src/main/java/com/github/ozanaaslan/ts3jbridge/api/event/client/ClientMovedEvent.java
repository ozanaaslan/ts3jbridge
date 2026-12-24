package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;

/** Someone (maybe you) changed channel: on their own, moved by someone, or kicked from the channel. */
public final class ClientMovedEvent extends ServerEvent {

    private final Client client;
    private final Channel from;
    private final Channel to;
    private final Client by;
    private final boolean kicked;
    private final String message;

    public ClientMovedEvent(Client client, Channel from, Channel to, Client by, boolean kicked, String message) {
        super(client.server());
        this.client = client;
        this.from = from;
        this.to = to;
        this.by = by;
        this.kicked = kicked;
        this.message = message == null ? "" : message;
    }

    public Client client() {
        return client;
    }

    public Channel from() {
        return from;
    }

    public Channel to() {
        return to;
    }

    /** Who moved or kicked them, or null if they moved themselves. */
    public Client by() {
        return by;
    }

    /** Whether they were kicked out of {@link #from()}. */
    public boolean wasKicked() {
        return kicked;
    }

    /** Move or kick message, may be empty. */
    public String message() {
        return message;
    }

    /** Whether you are the one who changed channel. */
    public boolean isSelf() {
        return client.isSelf();
    }
}
