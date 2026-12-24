package com.github.ozanaaslan.ts3jbridge.api.hook;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The places where the TeamSpeak client itself asks plugins for additions: right-click menus,
 * hotkeys and the info panel. Everything is removed when the module stops.
 *
 * <p>TeamSpeak asks for menu entries and hotkeys only once, while it loads the plugin. Register
 * them in {@code onEnable()}. An entry that is new because the module was installed or changed
 * while TeamSpeak was running shows up after the next start of TeamSpeak (the log says so).
 *
 * <p>Handlers run on TeamSpeak's main thread: keep them short.
 */
public interface Hooks {

    /** Adds an entry to the right-click menu of clients; the handler gets the clicked client. */
    Subscription clientMenu(String text, Consumer<Client> onClick);

    /** Adds an entry to the right-click menu of channels; the handler gets the clicked channel. */
    Subscription channelMenu(String text, Consumer<Channel> onClick);

    /**
     * Offers an action in TeamSpeak's hotkey settings, where the user binds a key to it.
     *
     * @param id short and stable (letters, digits, {@code . _ -}): the user's key binding refers to it
     * @param description what the user sees in the hotkey settings
     */
    Subscription hotkey(String id, String description, Runnable action);

    /**
     * Adds text (BBCode allowed) to the info panel while a client is selected. Return null for
     * nothing. Called often: answer from memory, never wait.
     */
    Subscription clientInfo(Function<Client, String> text);

    /** Like {@link #clientInfo}, while a channel is selected. */
    Subscription channelInfo(Function<Channel, String> text);

    /** Like {@link #clientInfo}, while the server is selected. */
    Subscription serverInfo(Function<Server, String> text);
}
