package dev.tsjava.api.client;

import dev.tsjava.api.sdk.Ts3Functions;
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
 * reads then throw {@link dev.tsjava.api.sdk.TeamSpeakException}. Any thread may use them.
 */
public final class Servers {

    private final Ts3Functions sdk;

    private Servers(Ts3Functions sdk) {
        this.sdk = sdk;
    }

    /** The object layer over these SDK functions. */
    public static Servers of(Ts3Functions sdk) {
        return new Servers(Objects.requireNonNull(sdk, "sdk"));
    }

    /** Every server tab, connected or not. */
    public List<Server> all() {
        List<Server> list = new ArrayList<>();
        for (long id : sdk.getServerConnectionHandlerList()) {
            list.add(new Server(sdk, id));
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
        return id == 0 ? Optional.empty() : Optional.of(new Server(sdk, id));
    }

    /** The server tab with this connection ID (as in events), without checking that it exists. */
    public Server get(long connectionId) {
        return new Server(sdk, connectionId);
    }
}
