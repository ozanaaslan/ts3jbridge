package com.github.ozanaaslan.ts3jbridge.runtime.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.client.Ban;
import com.github.ozanaaslan.ts3jbridge.api.client.Group;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.BanListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ConnectStatusChangeEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.FileTransferStatusEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.NewChannelCreatedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PermissionListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PermissionListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.PluginCommandEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerErrorEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupListEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerGroupListFinishedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.sdk.ServerPermissionErrorEvent;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.runtime.event.EventBusImpl;
import com.github.ozanaaslan.ts3jbridge.runtime.log.RuntimeLog;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Actions, commands and module messages against a server played by the test. */
class ActionsTest {

    private record Call(String name, Object[] args) {
        String code() {
            return (String) args[args.length - 1];
        }
    }

    private final List<Call> calls = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private final EventBusImpl bus = new EventBusImpl();
    private final Logger logger = RuntimeLog.inMemoryForTests().logger("t");
    private final EventBus events = bus.view("test", logger);
    private int codes;

    private final Ts3Functions sdk = (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class},
            (p, m, a) -> switch (m.getName()) {
                case "createReturnCode" -> "code" + codes++;
                case "getServerConnectionHandlerList" -> new long[] {1};
                case "getClientID" -> 7;
                case "getCurrentServerConnectionHandlerID" -> 1L;
                case "getConnectionStatus" -> 4;
                case "getClientVariableAsUInt64" -> 70L;
                case "flushClientSelfUpdates" -> throw new TeamSpeakException(3, "flush", "no change");
                case "requestClientMove" -> throw new TeamSpeakException(0x0702, "requestClientMove", "not connected");
                case "sendFile" -> {
                    calls.add(new Call(m.getName(), a));
                    bus.post(new FileTransferStatusEvent(5, 0x0811, "complete", 1, 1)); // before the ID is returned
                    yield 5;
                }
                default -> {
                    calls.add(new Call(m.getName(), a));
                    yield m.getReturnType() == int.class ? (Object) 0 : m.getReturnType() == long.class ? (Object) 0L : null;
                }
            });
    private final Server server = Servers.of(sdk, events, () -> "plugin", logger).get(1);
    private final TeamSpeak teamSpeak = (TeamSpeak) Proxy.newProxyInstance(TeamSpeak.class.getClassLoader(), new Class<?>[] {TeamSpeak.class}, (p, m, a) -> {
        if (m.getName().equals("servers")) {
            return Servers.of(sdk, bus.view("other", logger), () -> "plugin", logger);
        }
        shown.add((String) a[0]);
        return null;
    });

    private Call last(String name) {
        Call c = calls.get(calls.size() - 1);
        assertEquals(name, c.name);
        return c;
    }

    private ServerErrorEvent answer(Call c, int error) {
        return bus.post(new ServerErrorEvent(1, error == 0 ? "ok" : "refused", error, c.code(), ""));
    }

    private static <T> List<String> watch(Action<T> action) {
        List<String> log = new ArrayList<>();
        action.onDone(v -> log.add("done " + v)).onError(e -> log.add(e.reason() + "/" + e.missingPermission()));
        return log;
    }

    @Test
    void reportsSuccessAndRefusal() {
        List<String> ok = watch(server.client(9).kickFromServer("bye"));
        assertTrue(ok.isEmpty());
        assertTrue(answer(last("requestClientKickFromServer"), 0).isCancelled());
        assertEquals(List.of("done null"), ok);

        List<String> refused = watch(server.client(9).poke("x"));
        assertTrue(answer(last("requestClientPoke"), 0x0200).isCancelled(), "handled, so TeamSpeak must not show it");
        assertEquals(List.of("refused/"), refused);

        server.client(9).poke("x");
        assertFalse(answer(last("requestClientPoke"), 0x0200).isCancelled(), "nobody looks at it, so TeamSpeak shows it");
        assertFalse(bus.post(new ServerErrorEvent(1, "x", 5, "someone else's", "")).isCancelled());
    }

    @Test
    void namesTheMissingPermission() {
        List<String> log = watch(server.client(9).ban(60, null));
        bus.post(new ServerPermissionErrorEvent(1, "insufficient", 0x0a08, last("banclient").code(), 33));
        assertTrue(log.isEmpty(), "asks for the names first");
        last("requestPermissionList");
        bus.post(new PermissionListEvent(1, 33, "i_client_ban_power", ""));
        bus.post(new PermissionListFinishedEvent(1));
        assertEquals(List.of("insufficient/i_client_ban_power"), log);
    }

    @Test
    void aPersonIsFoundByUniqueIdAlsoWhileOffline() {
        TeamSpeak ts = new TeamSpeak() {
            @Override
            public void printToCurrentTab(String message) {}

            @Override
            public void printToTab(long connectionId, MessageTarget target, String message) {}

            @Override
            public long currentConnectionId() {
                return 1;
            }

            @Override
            public String clientLibVersion() {
                return "";
            }

            @Override
            public Ts3Functions sdk() {
                return (Ts3Functions) Proxy.newProxyInstance(Ts3Functions.class.getClassLoader(), new Class<?>[] {Ts3Functions.class}, (p, m, a) -> switch (m.getName()) {
                    case "getServerConnectionHandlerList" -> new long[] {1};
                    case "getConnectionStatus" -> 4;
                    case "getClientList" -> new int[] {3, 4, 5};
                    case "getClientID" -> 7;
                    case "getClientVariableAsString" -> {
                        if ((int) a[1] == 3) {
                            throw new TeamSpeakException(0x0200, "left", "left");
                        }
                        yield (int) a[1] == 5 ? "me=" : "other=";
                    }
                    default -> null;
                });
            }
        };
        assertEquals(5, ts.user("me=").clients().get(0).id());
        assertTrue(ts.user("me=").isOnline());
        assertEquals(ts.user("me="), ts.user(ts.servers().get(1).client(5)));
        assertFalse(ts.user("gone=").isOnline());
        assertTrue(ts.user("gone=").nickname().isEmpty());

        List<String> name = watch(ts.user("gone=").lastNicknameOn(server));
        last("requestClientNamefromUID");
        bus.post(new com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientNamefromUIDEvent(1, "somebody else=", 8, "Wrong"));
        assertTrue(name.isEmpty());
        bus.post(new com.github.ozanaaslan.ts3jbridge.api.event.sdk.ClientNamefromUIDEvent(1, "gone=", 9, "Nova"));
        assertEquals(List.of("done Nova"), name);
    }

    @Test
    void immediateResults() {
        assertEquals(List.of("done null"), watch(server.setNickname("same")));
        List<String> move = watch(server.client(9).moveTo(server.channel(2)));
        assertEquals(1, move.size());
        assertTrue(move.get(0).contains("not connected"), move.toString());
    }

    @Test
    void listsOfOneKindRunOneAfterTheOther() {
        List<String> first = watch(server.groups().map(g -> g.stream().map(Group::name).toList()));
        List<String> second = watch(server.group("ADMIN").map(Group::id));
        assertEquals(1, calls.size());
        bus.post(new ServerGroupListEvent(2, 1, "other server", 1, 0, 0));
        bus.post(new ServerGroupListEvent(1, 6, "Admin", 0, 0, 0));
        bus.post(new ServerGroupListEvent(1, 8, "Admin", 1, 0, 0));
        bus.post(new ServerGroupListFinishedEvent(1));
        assertEquals(List.of("done [Admin, Admin]"), first);
        assertEquals(2, calls.size());
        bus.post(new ServerGroupListEvent(1, 6, "Admin", 0, 0, 0));
        bus.post(new ServerGroupListEvent(1, 8, "Admin", 1, 0, 0));
        bus.post(new ServerGroupListFinishedEvent(1));
        assertEquals(List.of("done 8"), second, "the regular group, not the template");
        List<String> unknown = watch(server.group("nope"));
        bus.post(new ServerGroupListFinishedEvent(1));
        assertEquals(List.of("there is no server group 'nope'/"), unknown);
    }

    @Test
    void bansComeInPages() {
        List<String> log = watch(server.bans().map(List::size));
        Call page = last("requestBanList");
        for (int i = 0; i < 100; i++) {
            bus.post(new BanListEvent(1, i, "", "", "uid", "", 0, 0, "me", 1, "me", "spam", 0, "Bad"));
        }
        answer(page, 0);
        Call next = last("requestBanList");
        assertEquals(100L, next.args[1]);
        answer(next, 0x0501); // no more rows
        assertEquals(List.of("done 100"), log);
        new Ban(server, 4, "", "", "", "", "", "", null, 0).remove();
        assertEquals(4L, last("bandel").args[1]);
    }

    @Test
    void createsChannels() {
        List<String> log = watch(server.newChannel("Room").maxClients(5).permanent().save().map(c -> c.id()));
        last("flushChannelCreation");
        bus.post(new NewChannelCreatedEvent(1, 40, 0, 8, "someone", "uid"));
        assertTrue(log.isEmpty());
        bus.post(new NewChannelCreatedEvent(1, 41, 0, 7, "me", "uid"));
        assertEquals(List.of("done 41"), log);
    }

    @Test
    void transfersEndWithTheirStatusOrTheConnection() {
        assertEquals(List.of("done null"), watch(server.channel(2).upload(Path.of("cat.png"), "pictures")));
        assertEquals("/pictures/cat.png", last("sendFile").args[3]);
        List<String> log = watch(server.client(9).poke("x"));
        bus.post(new ConnectStatusChangeEvent(1, 0, 0));
        assertEquals(List.of("the connection was closed/"), log);
    }

    private void message(String text, boolean own) {
        bus.post(new MessageReceivedEvent(server, MessageReceivedEvent.Kind.PRIVATE, server.client(own ? 7 : 9), "x", "uid", text, own));
    }

    @Test
    void commandsAnswer() {
        CommandsImpl commands = new CommandsImpl("Mod", events, teamSpeak, logger);
        commands.add("add", c -> c.number(0, 0) + c.number(1, 10));
        commands.add("say", c -> c.text());
        commands.add("bad", c -> {
            throw new java.io.IOException("broken");
        });
        commands.add("move", c -> c.from().moveTo(server.channel(2)));
        commands.addForEveryone("hi", c -> "hello " + c.arg(0, "you"));
        message(" !ADD 5", true);
        message("!add 5 6", false);
        message("!say  a   b", true);
        message("!bad", true);
        message("!move", true);
        assertEquals("[b]Mod:[/b] 15", shown.get(0));
        assertEquals("[b]Mod:[/b] a   b", shown.get(1));
        assertTrue(shown.get(2).contains("broken"));
        assertTrue(shown.get(3).startsWith("[b]Mod:[/b] Could not move"), shown.toString());
        assertEquals(4, shown.size());
        message("!hi", false);
        assertEquals("hello you", last("requestSendPrivateTextMsg").args[1]);
        assertThrows(IllegalArgumentException.class, () -> commands.add("two words", c -> null));
    }

    @Test
    void peersReceiveWholeMessagesOnly() {
        PeersImpl peers = new PeersImpl("mod", events, teamSpeak);
        List<String> got = new ArrayList<>();
        peers.onMessage((from, text) -> got.add(from.id() + " " + text));
        String text = "äöü 🎲 ".repeat(100);
        peers.sendTo(server.client(9), text);
        List<String> parts = new ArrayList<>();
        while (parts.size() < calls.size()) { // each part is sent once the one before was accepted
            Call c = calls.get(parts.size());
            assertEquals("sendPluginCommand", c.name);
            assertEquals(2, c.args[3]);
            assertTrue(((String) c.args[2]).length() < 1000);
            parts.add((String) c.args[2]);
            answer(c, 0);
        }
        assertTrue(parts.size() > 1);
        for (int i = parts.size() - 1; i >= 0; i--) {
            assertTrue(got.isEmpty());
            bus.post(new PluginCommandEvent(1, "ts3jbridge", parts.get(i), 9, "x", "uid"));
        }
        assertEquals(List.of("9 " + text), got);
        got.clear();
        for (String bad : List.of("", "ts3jbridge1 mod a 1/1", "ts3jbridge1 mod a 2/1 eA", "ts3jbridge1 mod a 0/0 eA", "ts3jbridge1 mod a 1/999 eA", "ts3jbridge1 mod a 1/1 ***",
                "ts3jbridge1 other a 1/1 eA", "ts3jbridge1 mod a -1/1 eA")) {
            bus.post(new PluginCommandEvent(1, "ts3jbridge", bad, 9, "x", "uid"));
        }
        bus.post(new PluginCommandEvent(1, "ts3jbridge", "ts3jbridge1 mod a 1/1 eA", 7, "me", "uid")); // your own
        assertEquals(List.of(), got);
        assertThrows(IllegalArgumentException.class, () -> peers.send("x".repeat(8001)));
    }
}
