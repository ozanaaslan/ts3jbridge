package com.github.ozanaaslan.ts3jbridge.runtime.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.client.Channel;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerConnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientMoveMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ConnectStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.TextMessageEvent;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ChannelProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.ClientProperties;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClientEventsTest {

    // A tiny server: channels 1 "Lobby" (first), 3 "Gaming" (after 1) with child 4 "Room";
    // clients 7 (you, in Lobby) and 9 "Alice" (in Room).
    private static final long SERVER = 5;
    private static final Map<Long, String> NAMES = Map.of(1L, "Lobby", 3L, "Gaming", 4L, "Room");
    private static final Map<Long, Long> PARENT = Map.of(1L, 0L, 3L, 0L, 4L, 3L);
    private static final Map<Long, Long> ORDER = Map.of(1L, 0L, 3L, 1L, 4L, 0L);

    /** Clients the fake no longer knows, like the real client when it reports that someone left. */
    private final Set<Integer> forgotten = new HashSet<>();

    private Ts3Functions fakeSdk() {
        return (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getServerConnectionHandlerList" -> new long[] {SERVER};
                    case "getCurrentServerConnectionHandlerID" -> SERVER;
                    case "getConnectionStatus" -> 4;
                    case "getChannelList" -> new long[] {3, 4, 1}; // deliberately unordered
                    case "getParentChannelOfChannel" -> PARENT.get((Long) args[1]);
                    case "getChannelVariableAsString" -> (int) args[2] == ChannelProperties.NAME.value() ? NAMES.get((Long) args[1]) : "";
                    case "getChannelVariableAsUInt64" -> ORDER.get((Long) args[1]);
                    case "getChannelVariableAsInt" -> 0;
                    case "getChannelIDFromChannelNames" -> List.of((String[]) args[1]).equals(List.of("Gaming", "Room")) ? 4L : 0L;
                    case "getClientList" -> new int[] {7, 9};
                    case "getClientID" -> 7;
                    case "getChannelOfClient" -> (int) args[1] == 7 ? 1L : 4L;
                    case "getChannelClientList" -> (Long) args[1] == 4L ? new int[] {9} : (Long) args[1] == 1L ? new int[] {7} : new int[0];
                    case "getClientVariableAsString", "getClientSelfVariableAsString" -> {
                        int client = method.getName().contains("Self") ? 7 : (int) args[1];
                        int flag = (int) args[args.length - 1];
                        if (forgotten.contains(client)) {
                            throw new TeamSpeakException(0x0200, method.getName(), "invalid client ID");
                        }
                        yield flag == ClientProperties.NICKNAME.value() ? (client == 7 ? "Me" : "Alice") : "uid-" + client;
                    }
                    case "getServerVariableAsString" -> "Test server";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void objectsReadTheTreeInOrder() {
        Servers servers = Servers.of(fakeSdk());
        Server server = servers.current().orElseThrow();
        assertTrue(server.isConnected());
        assertEquals(List.of("Lobby", "Gaming"), server.rootChannels().stream().map(Channel::name).toList());
        Channel room = server.channelAt("Gaming", "Room").orElseThrow();
        assertEquals(List.of("Gaming", "Room"), room.path());
        assertEquals("Alice", room.clients().get(0).nickname());
        assertEquals("Me", server.self().nickname());
        assertTrue(server.self().isSelf());
        assertEquals("Lobby", server.currentChannel().name());
        assertEquals(List.of("Alice"), server.findClients("ali").stream().map(c -> c.nickname()).toList());
        assertTrue(server.channelAt("Nope").isEmpty());
    }

    @Test
    void rawEventsBecomeFriendlyOnes() {
        List<Object> posted = new ArrayList<>();
        EventBusImpl bus = new EventBusImpl();
        EventBus view = bus.view("ts3jbridge", com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog.inMemoryForTests().logger("t"));
        ClientEvents.install(Servers.of(fakeSdk()), view);
        bus.view("test", com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog.inMemoryForTests().logger("t")).subscribe(com.github.ozanaaslan.ts3jbridge.api.event.client.ServerEvent.class, posted::add);

        bus.post(new ConnectStatusChangeEvent(SERVER, 4, 0));
        bus.post(new ClientMoveEvent(SERVER, 9, 0, 4, 0, ""));
        bus.post(new ClientMoveMovedEvent(SERVER, 9, 4, 1, 1, 7, "Me", "uid-7", "come here"));
        forgotten.add(9);
        bus.post(new ClientMoveEvent(SERVER, 9, 1, 0, 2, "bye"));
        bus.post(new TextMessageEvent(SERVER, 1, 7, 9, "Alice", "uid-9", "hi", 0));

        assertTrue(posted.get(0) instanceof ServerConnectedEvent);
        ClientJoinedEvent joined = (ClientJoinedEvent) posted.get(1);
        assertEquals("Room", joined.channel().name());
        ClientMovedEvent moved = (ClientMovedEvent) posted.get(2);
        assertEquals("Lobby", moved.to().name());
        assertEquals("Me", moved.by().nickname());
        assertFalse(moved.wasKicked());
        ClientLeftEvent left = (ClientLeftEvent) posted.get(3);
        assertEquals(ClientLeftEvent.Reason.LEFT, left.reason());
        assertEquals("Alice", left.nickname());
        assertEquals("uid-9", left.uniqueId());
        assertNull(left.byName());
        MessageReceivedEvent msg = (MessageReceivedEvent) posted.get(4);
        assertEquals(MessageReceivedEvent.Kind.PRIVATE, msg.kind());
        assertFalse(msg.isOwn());
        assertEquals(5, posted.size());
    }
}
