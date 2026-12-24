package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;

/**
 * Someone left the server. The client is gone by now, so this event carries what was known about
 * them instead of a {@link com.github.ozanaaslan.ts3jbridge.api.client.Client}.
 */
public final class ClientLeftEvent extends ServerEvent {

    public enum Reason {
        /** Disconnected on their own. */
        LEFT,
        /** Connection timed out. */
        TIMEOUT,
        KICKED,
        BANNED
    }

    private final int clientId;
    private final String nickname;
    private final String uniqueId;
    private final Channel fromChannel;
    private final Reason reason;
    private final String message;
    private final String byName;

    public ClientLeftEvent(Server server, int clientId, String nickname, String uniqueId, Channel fromChannel,
                           Reason reason, String message, String byName) {
        super(server);
        this.clientId = clientId;
        this.nickname = nickname;
        this.uniqueId = uniqueId;
        this.fromChannel = fromChannel;
        this.reason = reason;
        this.message = message == null ? "" : message;
        this.byName = byName;
    }

    public int clientId() {
        return clientId;
    }

    /** Their nickname, or "" if the client no longer knew it. */
    public String nickname() {
        return nickname;
    }

    /** Their unique identity, or "" if the client no longer knew it. */
    public String uniqueId() {
        return uniqueId;
    }

    public Channel fromChannel() {
        return fromChannel;
    }

    public Reason reason() {
        return reason;
    }

    /** Their leave message, or the kick/ban reason. */
    public String message() {
        return message;
    }

    /** Who kicked or banned them, or null. */
    public String byName() {
        return byName;
    }
}
