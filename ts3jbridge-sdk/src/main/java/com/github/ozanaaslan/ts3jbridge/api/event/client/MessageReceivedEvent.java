package com.github.ozanaaslan.ts3jbridge.api.event.client;

import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;

/**
 * A chat message: private, channel or server chat. Your own messages arrive too ({@link #isOwn()}).
 * To hide a message from the chat window, cancel the raw {@code event.sdk.TextMessageEvent} instead.
 */
public final class MessageReceivedEvent extends ServerEvent {

    public enum Kind {
        PRIVATE,
        CHANNEL,
        SERVER
    }

    private final Kind kind;
    private final Client from;
    private final String fromName;
    private final String fromUniqueId;
    private final String text;
    private final boolean own;

    public MessageReceivedEvent(Server server, Kind kind, Client from, String fromName, String fromUniqueId, String text, boolean own) {
        super(server);
        this.kind = kind;
        this.from = from;
        this.fromName = fromName;
        this.fromUniqueId = fromUniqueId;
        this.text = text;
        this.own = own;
    }

    public Kind kind() {
        return kind;
    }

    /** The sender. */
    public Client from() {
        return from;
    }

    public String fromName() {
        return fromName;
    }

    public String fromUniqueId() {
        return fromUniqueId;
    }

    /** The message, with BBCode as sent. */
    public String text() {
        return text;
    }

    /** Whether you sent it. */
    public boolean isOwn() {
        return own;
    }

    /** Replies where the message came from: privately, in the channel or in the server chat. */
    public com.github.ozanaaslan.ts3jbridge.api.client.Action<Void> reply(String text) {
        return switch (kind) {
            case PRIVATE -> from.sendMessage(text);
            case CHANNEL -> server().currentChannel().sendMessage(text);
            case SERVER -> server().sendMessage(text);
        };
    }
}
