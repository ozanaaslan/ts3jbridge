package com.github.ozanaaslan.ts3jbridge.runtime.event;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.EventPriority;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.PokedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerConnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerDisconnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.TalkingChangedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientBanFromServerEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientKickFromChannelEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientDisplayNameChangedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientKickFromServerEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveSubscriptionEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveTimeoutEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientPokeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ConnectStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.TalkStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.TextMessageEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.UpdateClientEvent;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ConnectStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TalkStatus;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TextMessageTargetMode;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Turns the raw SDK events into the friendly ones of {@code com.github.ozanaaslan.ts3jbridge.api.event.client}. Runs at
 * MONITOR priority, i.e. after every handler of the raw event, and posts on the same bus.
 */
public final class ClientEvents {

    private final Servers servers;
    private final EventBus bus;
    /** Who was seen, by connection and client ID: the client forgets people before it reports that they left. */
    private final Map<Long, Map<Integer, Known>> known = new ConcurrentHashMap<>();

    private record Known(String nickname, String uniqueId) {}

    private ClientEvents(Servers servers, EventBus bus) {
        this.servers = servers;
        this.bus = bus;
    }

    /** Registers the translation on {@code bus} (a view owned by the runtime). */
    public static void install(Servers servers, EventBus bus) {
        ClientEvents t = new ClientEvents(servers, bus);
        bus.subscribe(ConnectStatusChangeEvent.class, EventPriority.MONITOR, false, t::status);
        bus.subscribe(ClientMoveEvent.class, EventPriority.MONITOR, false, t::move);
        bus.subscribe(ClientMoveMovedEvent.class, EventPriority.MONITOR, false, t::moved);
        bus.subscribe(ClientKickFromChannelEvent.class, EventPriority.MONITOR, false, t::kickedFromChannel);
        bus.subscribe(ClientMoveTimeoutEvent.class, EventPriority.MONITOR, false, e -> t.left(e.connectionId(), e.clientID(),
                e.oldChannelID(), ClientLeftEvent.Reason.TIMEOUT, e.timeoutMessage(), null));
        bus.subscribe(ClientKickFromServerEvent.class, EventPriority.MONITOR, false, e -> t.left(e.connectionId(), e.clientID(),
                e.oldChannelID(), ClientLeftEvent.Reason.KICKED, e.kickMessage(), e.kickerName()));
        bus.subscribe(ClientBanFromServerEvent.class, EventPriority.MONITOR, false, e -> t.left(e.connectionId(), e.clientID(),
                e.oldChannelID(), ClientLeftEvent.Reason.BANNED, e.kickMessage(), e.kickerName()));
        bus.subscribe(ClientMoveSubscriptionEvent.class, EventPriority.MONITOR, false, e -> t.remember(e.connectionId(), e.clientID()));
        bus.subscribe(UpdateClientEvent.class, EventPriority.MONITOR, false, e -> t.remember(e.connectionId(), e.clientID()));
        bus.subscribe(ClientDisplayNameChangedEvent.class, EventPriority.MONITOR, false, e -> t.remember(e.connectionId(), e.clientID()));
        bus.subscribe(TextMessageEvent.class, EventPriority.MONITOR, false, t::message);
        bus.subscribe(ClientPokeEvent.class, EventPriority.MONITOR, false, t::poke);
        bus.subscribe(TalkStatusChangeEvent.class, EventPriority.MONITOR, false, t::talk);
    }

    private void status(ConnectStatusChangeEvent e) {
        Server server = servers.get(e.connectionId());
        if (e.newStatus() == ConnectStatus.CONNECTION_ESTABLISHED) {
            for (Client c : server.clients()) {
                remember(server.id(), c.id());
            }
            bus.post(new ServerConnectedEvent(server));
        } else if (e.newStatus() == ConnectStatus.DISCONNECTED) {
            known.remove(server.id());
            bus.post(new ServerDisconnectedEvent(server, e.errorNumber()));
        }
    }

    private void move(ClientMoveEvent e) {
        Server server = servers.get(e.connectionId());
        if (e.newChannelID() != 0) {
            remember(e.connectionId(), e.clientID());
        }
        if (e.oldChannelID() == 0) {
            bus.post(new ClientJoinedEvent(server.client(e.clientID()), server.channel(e.newChannelID())));
        } else if (e.newChannelID() == 0) {
            left(e.connectionId(), e.clientID(), e.oldChannelID(), ClientLeftEvent.Reason.LEFT, e.moveMessage(), null);
        } else {
            bus.post(new ClientMovedEvent(server.client(e.clientID()), server.channel(e.oldChannelID()),
                    server.channel(e.newChannelID()), null, false, e.moveMessage()));
        }
    }

    private void moved(ClientMoveMovedEvent e) {
        Server server = servers.get(e.connectionId());
        if (e.newChannelID() == 0 || e.oldChannelID() == 0) {
            return;
        }
        bus.post(new ClientMovedEvent(server.client(e.clientID()), server.channel(e.oldChannelID()),
                server.channel(e.newChannelID()), e.moverID() == 0 ? null : server.client(e.moverID()), false, e.moveMessage()));
    }

    private void kickedFromChannel(ClientKickFromChannelEvent e) {
        Server server = servers.get(e.connectionId());
        bus.post(new ClientMovedEvent(server.client(e.clientID()), server.channel(e.oldChannelID()),
                server.channel(e.newChannelID()), e.kickerID() == 0 ? null : server.client(e.kickerID()), true, e.kickMessage()));
    }

    private void left(long connectionId, int clientId, long fromChannel, ClientLeftEvent.Reason reason, String message, String by) {
        Server server = servers.get(connectionId);
        Map<Integer, Known> seen = known.get(connectionId);
        Known who = seen == null ? null : seen.remove(clientId);
        if (who == null) {
            who = read(server.client(clientId));
        }
        bus.post(new ClientLeftEvent(server, clientId, who.nickname(), who.uniqueId(),
                server.channel(fromChannel), reason, message, by));
    }

    private void remember(long connectionId, int clientId) {
        Known now = read(servers.get(connectionId).client(clientId));
        if (!now.nickname().isEmpty()) { // empty: already gone, keep what we had
            known.computeIfAbsent(connectionId, k -> new ConcurrentHashMap<>()).put(clientId, now);
        }
    }

    private static Known read(Client c) {
        return new Known(quietly(c::nickname), quietly(c::uniqueId));
    }

    private void message(TextMessageEvent e) {
        Server server = servers.get(e.connectionId());
        TextMessageTargetMode mode = e.targetMode();
        MessageReceivedEvent.Kind kind = mode == TextMessageTargetMode.CLIENT ? MessageReceivedEvent.Kind.PRIVATE
                : mode == TextMessageTargetMode.CHANNEL ? MessageReceivedEvent.Kind.CHANNEL : MessageReceivedEvent.Kind.SERVER;
        boolean own;
        try {
            own = e.fromID() == server.self().id();
        } catch (RuntimeException ex) {
            own = false;
        }
        bus.post(new MessageReceivedEvent(server, kind, server.client(e.fromID()), e.fromName(), e.fromUniqueIdentifier(), e.message(), own));
    }

    private void poke(ClientPokeEvent e) {
        Server server = servers.get(e.connectionId());
        bus.post(new PokedEvent(server, server.client(e.fromClientID()), e.pokerName(), e.message()));
    }

    private void talk(TalkStatusChangeEvent e) {
        Server server = servers.get(e.connectionId());
        bus.post(new TalkingChangedEvent(server.client(e.clientID()), e.status() == TalkStatus.TALKING, e.isReceivedWhisper() != 0));
    }

    private static String quietly(Supplier<String> read) {
        try {
            String s = read.get();
            return s == null ? "" : s;
        } catch (RuntimeException e) {
            return "";
        }
    }
}
