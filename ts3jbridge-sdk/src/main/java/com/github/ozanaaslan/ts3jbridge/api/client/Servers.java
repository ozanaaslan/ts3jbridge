package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The client's server connections (one per server tab) as objects. Get it from
 * {@code context.teamSpeak().servers()}.
 *
 * <p>All objects of this package are light handles (a connection ID plus a channel or client ID)
 * that read their values from the client when asked, so they are always current and cost nothing
 * to keep. A handle whose channel or client is gone answers {@code exists() == false}; other
 * reads then throw {@link com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException}. Any thread may use them.
 */
public final class Servers {

    private final Ts3Functions sdk;
    private final Requests requests;

    private Servers(Ts3Functions sdk, Requests requests) {
        this.sdk = sdk;
        this.requests = requests;
    }

    /** The object layer over these SDK functions. Without events, actions cannot be confirmed and always seem to work. */
    public static Servers of(Ts3Functions sdk) {
        return new Servers(Objects.requireNonNull(sdk, "sdk"), Requests.UNCONFIRMED);
    }

    /** For the runtime: actions report what the server answered. {@code pluginId} may give null until TeamSpeak has set it. */
    public static Servers of(Ts3Functions sdk, com.github.ozanaaslan.ts3jbridge.api.event.EventBus events, java.util.function.Supplier<String> pluginId,
                             com.github.ozanaaslan.ts3jbridge.api.log.Logger logger) {
        return new Servers(Objects.requireNonNull(sdk, "sdk"), new Requests(sdk, events, pluginId, logger));
    }

    /** Every server tab, connected or not. */
    public List<Server> all() {
        List<Server> list = new ArrayList<>();
        for (long id : sdk.getServerConnectionHandlerList()) {
            list.add(new Server(sdk, requests, id));
        }
        return list;
    }

    /** Server tabs that are fully connected. */
    public List<Server> connected() {
        return all().stream().filter(Server::isConnected).toList();
    }

    /** The server tab the user is looking at. */
    public Optional<Server> current() {
        long id = sdk.getCurrentServerConnectionHandlerID();
        return id == 0 ? Optional.empty() : Optional.of(new Server(sdk, requests, id));
    }

    /** The server tab with this connection ID (as in events), without checking that it exists. */
    public Server get(long connectionId) {
        return new Server(sdk, requests, connectionId);
    }
}
