package com.github.ozanaaslan.ts3jbridge.api.peer;

import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import java.util.function.BiConsumer;

/**
 * Talks to the same module in other people's clients, without anything showing up in the chat. Only
 * people who have ts3jbridge and this module receive it.
 *
 * <p>The text can hold up to {@link #MAX_BYTES} bytes (UTF-8). It travels through the server as a few small
 * commands, so send changes, not a constant stream: servers disconnect clients that send too much.
 *
 * <p>Anybody can send anything here. Treat what arrives like a chat message from a stranger.
 */
public interface Peers {

    int MAX_BYTES = 8000;

    /** To everybody in your current channel. */
    Action<Void> send(String text);

    /** To everybody in your channel on this server, also while another server's tab is in front. */
    Action<Void> sendToChannel(Server server, String text);

    /** To everybody on this server. */
    Action<Void> sendToServer(Server server, String text);

    /** To one person. */
    Action<Void> sendTo(Client client, String text);

    /** Calls the handler with sender and text. What you send yourself does not come back. */
    Subscription onMessage(BiConsumer<Client, String> handler);
}
