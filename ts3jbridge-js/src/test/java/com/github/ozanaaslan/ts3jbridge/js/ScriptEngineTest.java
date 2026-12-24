package com.github.ozanaaslan.ts3jbridge.js;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.audio.Audio;
import com.github.ozanaaslan.ts3jbridge.api.audio.Sound;
import com.github.ozanaaslan.ts3jbridge.api.audio.Space;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.client.Servers;
import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.EventBus;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.PokedEvent;
import com.github.ozanaaslan.ts3jbridge.api.hook.Hooks;
import com.github.ozanaaslan.ts3jbridge.api.log.Logger;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleContext;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleDescriptor;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions;
import com.github.ozanaaslan.ts3jbridge.api.ui.ClientObjects;
import com.github.ozanaaslan.ts3jbridge.api.ui.EventInterceptor;
import com.github.ozanaaslan.ts3jbridge.api.ui.InterceptedEvent;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalEvent;
import com.github.ozanaaslan.ts3jbridge.api.ui.SignalHandler;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptEngineTest {

    private record Handler(Class<?> type, Consumer<Object> consumer) {}

    @TempDir
    Path data;

    private final BlockingQueue<String> out = new LinkedBlockingQueue<>();
    private final List<Handler> handlers = new ArrayList<>();
    private final List<SignalHandler> signals = new ArrayList<>();
    private Function<Client, String> clientInfo;
    private EventInterceptor interceptor;
    private java.util.function.BiConsumer<Client, String> peer;
    private ScriptEngine engine;
    private com.github.ozanaaslan.ts3jbridge.api.widget.WidgetContent shown;

    @AfterEach
    void stop() {
        if (engine != null) {
            engine.stop();
        }
    }

    private static <T> T fake(Class<T> type, InvocationHandler h) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, h));
    }

    private final Ts3Functions sdk = fake(Ts3Functions.class, (p, m, a) -> switch (m.getName()) {
        case "getCurrentServerConnectionHandlerID" -> 1L;
        case "getClientVariableAsString", "getClientSelfVariableAsString", "getChannelVariableAsString" -> "Anna";
        case "getClientList" -> new int[] {7, 8};
        case "getChannelClientList" -> new int[] {7, 8};
        case "getChannelList" -> new long[] {1};
        case "getClientID" -> 7;
        case "requestClientKickFromServer" -> throw new com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException(0x0a08, "kick", "not allowed");
        case "requestSendPrivateTextMsg" -> {
            out.add("sent to " + a[2] + ": " + a[1]);
            yield null;
        }
        default -> m.getReturnType() == int.class ? (Object) 0 : m.getReturnType() == long.class ? (Object) 0L : null;
    });

    @SuppressWarnings("unchecked")
    private void run(String script) throws ScriptException {
        TeamSpeak ts = fake(TeamSpeak.class, (p, m, a) -> switch (m.getName()) {
            case "servers" -> Servers.of(sdk);
            case "sdk" -> sdk;
            default -> {
                out.add((String) a[0]);
                yield null;
            }
        });
        EventBus bus = fake(EventBus.class, (p, m, a) -> {
            Handler h = new Handler((Class<?>) a[0], (Consumer<Object>) a[a.length - 1]);
            handlers.add(h);
            return (Subscription) () -> handlers.remove(h);
        });
        Hooks hooks = fake(Hooks.class, (p, m, a) -> {
            if (m.getName().equals("clientInfo")) {
                clientInfo = (Function<Client, String>) a[0];
            }
            return (Subscription) () -> {};
        });
        ClientObjects objects = fake(ClientObjects.class, (p, m, a) -> {
            if (m.getName().equals("onSignal")) {
                signals.add((SignalHandler) a[2]);
                return (Subscription) () -> {};
            }
            if (m.getName().equals("intercept")) {
                interceptor = (EventInterceptor) a[2];
                return (Subscription) () -> out.add("intercept ended");
            }
            if (m.getName().equals("change")) {
                out.add("change " + List.of(a));
                return (Subscription) () -> out.add("change ended");
            }
            return CompletableFuture.completedFuture(List.of("one", "two"));
        });
        Space space = fake(Space.class, (p, m, a) -> {
            out.add(m.getName() + (a == null ? "" : " " + a[0]));
            return null;
        });
        Audio audio = fake(Audio.class, (p, m, a) -> {
            if (m.getName().equals("space")) {
                return space;
            }
            out.add(m.getName());
            return m.getReturnType() == Subscription.class ? (Subscription) () -> out.add("effect ended") : fake(Sound.class, (q, n, b) -> null);
        });
        Ui ui = fake(Ui.class, (p, m, a) -> objects);
        ModuleDescriptor descriptor = fake(ModuleDescriptor.class, (p, m, a) -> "test");
        Logger logger = new Logger() {
            @Override
            public void log(Level level, String message, Object... args) {
                out.add(level + " " + (args.length == 0 ? message : args[0]));
            }

            @Override
            public String name() {
                return "test";
            }
        };
        ModuleContext context = fake(ModuleContext.class, (p, m, a) -> switch (m.getName()) {
            case "teamSpeak" -> ts;
            case "events" -> bus;
            case "hooks" -> hooks;
            case "audio" -> audio;
            case "ui" -> ui;
            case "widgets" -> (com.github.ozanaaslan.ts3jbridge.api.widget.Widgets) (id, title, content) -> {
                out.add("widget " + id);
                shown = content;
                return fake(com.github.ozanaaslan.ts3jbridge.api.widget.Widget.class, (q, n, b) -> n.getName().equals("updateEvery") ? q : null);
            };
            case "settings" -> fake(com.github.ozanaaslan.ts3jbridge.api.settings.Settings.class, (q, n, b) -> {
                Object[] value = {b[2]};
                List<Consumer<Object>> changed = new ArrayList<>();
                out.add(n.getName() + " " + b[0] + " " + b[1] + " " + b[2]);
                return fake(com.github.ozanaaslan.ts3jbridge.api.settings.Setting.class, (setting, k, c) -> switch (k.getName()) {
                    case "get" -> value[0];
                    case "set" -> {
                        value[0] = c[0];
                        changed.forEach(h -> h.accept(c[0]));
                        yield null;
                    }
                    case "onChange" -> {
                        changed.add((Consumer<Object>) c[0]);
                        yield setting;
                    }
                    default -> setting;
                });
            });
            case "peers" -> fake(com.github.ozanaaslan.ts3jbridge.api.peer.Peers.class, (q, n, b) -> {
                if (n.getName().equals("onMessage")) {
                    peer = (java.util.function.BiConsumer<Client, String>) b[0];
                    return (Subscription) () -> {};
                }
                out.add("peers " + b[b.length - 1]);
                return com.github.ozanaaslan.ts3jbridge.api.client.Action.completed(null);
            });
            case "descriptor" -> descriptor;
            case "logger" -> logger;
            case "dataFolder" -> data;
            default -> null;
        });
        engine = new ScriptEngine(context, "test.js");
        engine.start(script);
    }

    private void fire(Event e) {
        List.copyOf(handlers).stream().filter(h -> h.type.isInstance(e)).forEach(h -> h.consumer.accept(e));
    }

    private void message(String text, boolean own) {
        Server server = Servers.of(sdk).get(1);
        fire(new MessageReceivedEvent(server, MessageReceivedEvent.Kind.PRIVATE, server.client(9), "Ben", "uid", text, own));
    }

    private String next() throws InterruptedException {
        return out.poll(15, TimeUnit.SECONDS);
    }

    @Test
    void valuesAreProperties() throws Exception {
        run("show(me.nickname, server.clients.length, server.clients.map(c => c.id).join('+'), me.id === 7, server.clientByUid('x'));");
        assertEquals("Anna 2 7+8 true null", next());
    }

    @Test
    void modernSyntaxWorks() throws Exception {
        run("const {a, b} = {a: 1, b: 2}; const rest = {...{b}}; let s = 0; for (let x of [1, 2, 3]) s += x;"
                + "show(`${a} ${s}`, rest, [1, 2].includes(2), null ?? 'default', rest?.b, 2 ** 3);");
        assertEquals("1 6 {\"b\":2} true default 2 8", next());
    }

    @Test
    void commandsGetTheirWordsAndAnswerWhoeverAsked() throws Exception {
        run("command('add', {everyone: true}, (msg, a, b = 10) => Number(a) + Number(b)); command('mine', () => 'secret');");
        message("!add 1 2", true);
        assertEquals("[b]test:[/b] 3", next());
        message("!ADD 1", false);
        assertEquals("sent to 9: 11", next());
        message("!mine", false);
        message("!adder", true);
        message("!mine", true);
        assertEquals("[b]test:[/b] secret", next());
        assertTrue(out.isEmpty());
    }

    @Test
    void eventsCanBeStopped() throws Exception {
        run("const h = on('poke', e => { h.stop(); show(e.fromName, e.message); });");
        Server server = Servers.of(sdk).get(1);
        fire(new PokedEvent(server, server.client(9), "Ben", "hey"));
        assertEquals("Ben hey", next());
        fire(new PokedEvent(server, server.client(9), "Ben", "again"));
        assertTrue(handlers.isEmpty());
        assertTrue(out.isEmpty());
    }

    @Test
    void timersInfoSignalsAndFutures() throws Exception {
        run("after(0.05, () => show('later')); clientInfo(c => c.isTalking ? 'talking' : 'quiet ' + c.id);"
                + "onSignal('A', 'b', (x, y) => show('signal', x, y)); ui.objects().ofClass('Q').then(list => show(list.length, list[1]));");
        assertEquals("2 two", next());
        assertEquals("later", next());
        assertEquals("quiet 7", clientInfo.apply(Servers.of(sdk).get(1).client(7)));
        signals.get(0).handle(new SignalEvent(null, "b", List.of(5, "z")));
        assertEquals("signal 5 z", next());
    }

    @Test
    void storeSurvivesARestart() throws Exception {
        run("store.set('list', [1, {a: 'ä'}]);");
        engine.stop();
        assertTrue(Files.exists(data.resolve("store.json")));
        run("show(store.get('list')[1].a, store.get('missing', 'none'));");
        assertEquals("ä none", next());
    }

    @Test
    void errorsNameTheLine() throws Exception {
        ScriptException syntax = assertThrows(ScriptException.class, () -> run("let a = 1;\nlet b = ;"));
        assertTrue(syntax.getMessage().endsWith("(test.js, line 2)"), syntax.getMessage());
        ScriptException unknown = assertThrows(ScriptException.class, () -> run("\n\non('mesage', () => 1);"));
        assertTrue(unknown.getMessage().startsWith("Unknown event 'mesage'") && unknown.getMessage().endsWith("(test.js, line 3)"), unknown.getMessage());

        run("on('message', m => {\n  m.nothing.here;\n});");
        message("x", true);
        String logged = next();
        assertTrue(logged.startsWith("ERROR ") && logged.endsWith("(test.js, line 2)"), logged);
        assertTrue(next().contains("[color=red]"));
        message("x", true);
        assertTrue(next().startsWith("ERROR ")); // logged again, but shown in the chat only once
        assertTrue(out.isEmpty());
    }

    @Test
    void anEndlessLoopIsStoppedAndNothingWaitsForIt() throws Exception {
        run("on('message', () => { try { while (true) {} } finally { } }); onStop(() => show('bye')); clientInfo(c => 'x');");
        engine.maxSeconds = 1;
        message("x", true);
        long start = System.nanoTime();
        clientInfo.apply(Servers.of(sdk).get(1).client(7));
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1));
        assertTrue(next().startsWith("WARN"));
        String error = next();
        assertTrue(error.contains("endless loop"), error);
        next(); // the chat line
        engine.stop();
        assertEquals("bye", next());
    }

    @Test
    void interceptorsAnswerRightAway() throws Exception {
        run("intercept('QWidget', 'KeyPress', e => { if (e.key === 'Ctrl+W') e.cancel(); });");
        InterceptedEvent blocked = new InterceptedEvent(null, "KeyPress", 0, 0, "", "Ctrl+W", "");
        InterceptedEvent other = new InterceptedEvent(null, "KeyPress", 0, 0, "", "A", "a");
        interceptor.intercept(blocked);
        interceptor.intercept(other);
        assertTrue(blocked.isCancelled());
        assertTrue(!other.isCancelled());
    }

    @Test
    void aBusyScriptHardlyDelaysTheUi() throws Exception {
        run("on('message', () => { while (true) {} }); intercept('A', 'KeyPress', e => { while (true) {} });");
        engine.maxSeconds = 3;
        InterceptedEvent e = new InterceptedEvent(null, "KeyPress", 0, 0, "", "A", "a");
        long start = System.nanoTime();
        interceptor.intercept(e); // endless itself: stopped after a second
        assertTrue(next().contains("endless loop"));
        next(); // the chat line
        message("x", true);
        Thread.sleep(200);
        interceptor.intercept(e); // the script is busy: skipped
        assertTrue(next().startsWith("WARN"));
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(2), "took too long");
    }

    @Test
    void theTweaksExampleRuns() throws Exception {
        run(Files.readString(Path.of("..", "examples", "js", "client-tweaks.js")));
        message("!color red", true);
        assertEquals("change [QStatusBar, styleSheet, background: red]", next());
        assertEquals("[b]test:[/b] Status bar is red", next());
        message("!color off", true);
        assertEquals("change ended", next());
        next();
        message("!guard", true);
        assertEquals("[b]test:[/b] Closing the window is blocked now", next());
        InterceptedEvent close = new InterceptedEvent(null, "Close", 0, 0, "", "", "");
        interceptor.intercept(close);
        assertTrue(close.isCancelled());
        next();
        message("!guard", true);
        assertEquals("intercept ended", next());
    }

    @Test
    void theVoiceExampleRuns() throws Exception {
        run(Files.readString(Path.of("..", "examples", "js", "voice-fun.js")));
        message("!voice pitch -4", true);
        assertEquals("microphone", next());
        assertEquals("[b]test:[/b] Others now hear you with \"pitch\"", next());
        message("!voice nope", true);
        assertEquals("effect ended", next());
        assertTrue(next().contains("Unknown effect 'nope'"));
        next(); // the chat line
        message("!others", true);
        assertEquals("voices", next());
        next();
        message("!beep", true);
        assertEquals("speak", next());
    }

    @Test
    void widgetsAreDescribedInAFewLines() throws Exception {
        run("let n = 0; widget('My Counter', w => [w.title(n), 'plain', false && 'no', w.row(w.button('+', () => n++), w.list(['a', 'b'], (t, i) => show(t, i)))]);");
        assertEquals("widget my-counter", next());
        var column = (com.github.ozanaaslan.ts3jbridge.api.widget.Element.Column) shown.show(null);
        assertEquals(3, column.children().size());
        var row = (com.github.ozanaaslan.ts3jbridge.api.widget.Element.Row) column.children().get(2);
        ((com.github.ozanaaslan.ts3jbridge.api.widget.Element.Button) row.children().get(0)).onClick().run();
        ((com.github.ozanaaslan.ts3jbridge.api.widget.Element.Items) row.children().get(1)).onClick().accept(1);
        assertEquals("b 1", next());
        column = (com.github.ozanaaslan.ts3jbridge.api.widget.Element.Column) shown.show(null);
        assertEquals("1", ((com.github.ozanaaslan.ts3jbridge.api.widget.Element.Text) column.children().get(0)).text());
    }

    @Test
    void aWidgetErrorNamesTheLine() throws Exception {
        run("widget('W',\n w => w.nothing.x);");
        next();
        String message = assertThrows(ScriptException.class, () -> shown.show(null)).getMessage();
        assertTrue(message.endsWith("(test.js, line 2)"), message);
    }

    @Test
    void theWidgetExampleRuns() throws Exception {
        run(Files.readString(Path.of("..", "examples", "js", "widgets.js")));
        for (String w = next(); w != null; w = out.poll()) {
            assertTrue(w.startsWith("widget "), w);
            shown.show(null);
            shown.show(Servers.of(sdk).get(1));
        }
    }

    @Test
    void clientsCanBePlacedAround() throws Exception {
        run("space.circle(server.clients.filter(c => !c.isSelf), 2); space.place(me, 1, 2, 3); space.reset();");
        assertTrue(next().startsWith("circle [Client"));
        assertTrue(next().startsWith("place Client"));
        assertEquals("reset", next());
    }

    @Test
    void theExampleModuleRuns() throws Exception {
        run(Files.readString(Path.of("..", "examples", "js", "js-example.js")));
        assertEquals("INFO Ready", next());
        message("!dice 1", true);
        assertEquals("[b]test:[/b] You rolled 1 (1-1)", next());
        message("!count", true);
        assertEquals("[b]test:[/b] You used this command 1 times", next());
    }

    /** For {@link DocsTest}: starts a script, uses its commands, draws its widget, and returns what went wrong or null. */
    @Test
    void actionsWorkLikePromises() throws Exception {
        run("""
                command("kick", () => server.client(9).kickFromServer("bye"));
                server.client(9).kickFromServer("bye").catch(e => show("no: " + e.isPermissionProblem));
                server.client(9).sendMessage("a").then(() => 5).then(n => server.client(9).sendMessage("b" + n)).then(() => show("both"));
                server.client(9).sendMessage("c").then(() => server.client(9).kickFromServer("x")).catch(e => show("inner " + e.action));
                server.groups().then(list => show("groups " + list.length));
                server.newChannel("Room").topic("x").save().catch(e => show("channel " + e.reason));
                """);
        message("!kick", true);
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            seen.add(String.valueOf(out.poll(5, TimeUnit.SECONDS)));
        }
        assertTrue(seen.contains("no: true"), seen.toString());
        assertTrue(seen.contains("sent to 9: b5"), seen.toString());
        assertTrue(seen.contains("both"), seen.toString());
        assertTrue(seen.contains("inner kick from server"), seen.toString());
        assertTrue(seen.contains("groups 0"), seen.toString());
        assertTrue(seen.contains("channel the server did not report the new channel"), seen.toString());
        assertTrue(seen.stream().anyMatch(l -> l.startsWith("[b]test:[/b] Could not kick from server")), seen.toString());
    }

    @Test
    void settingsAreProperties() throws Exception {
        run("""
                const o = settings({ on: true, size: { label: "Size", value: 5, max: 9, help: "h" }, color: { value: "red", options: ["red", "blue"] } },
                    (name, v) => show(name + "=" + v));
                show(o.on === true, o.size + 1, o.color);
                o.size = 7;
                try { o.size = "big"; } catch (e) { show("refused"); }
                """);
        assertEquals("check on on true", out.poll(5, TimeUnit.SECONDS));
        assertEquals("number size Size 5", out.poll(5, TimeUnit.SECONDS));
        assertEquals("choice color color red", out.poll(5, TimeUnit.SECONDS));
        assertEquals("true 6 red", out.poll(5, TimeUnit.SECONDS));
        assertEquals("refused", out.poll(5, TimeUnit.SECONDS));
        assertEquals("size=7", out.poll(5, TimeUnit.SECONDS));
    }

    @Test
    void examplesRun() throws Exception {
        try (var files = Files.list(Path.of("..", "examples", "js"))) {
            for (Path p : files.toList()) {
                String problem = new ScriptEngineTest().tryScript(Files.readString(p));
                // tryScript calls every command with "5 anna", which voice-fun.js rightly refuses.
                assertTrue(problem == null || problem.contains("Unknown effect '5'"), p + ": " + problem);
            }
        }
    }

    @Test
    void peersExchangeValues() throws Exception {
        run("""
                peers.on((from, v) => show(from.nickname + " " + v.x));
                peers.send({ x: 1 });
                """);
        assertEquals("peers {\"x\":1}", out.poll(5, TimeUnit.SECONDS));
        peer.accept(Servers.of(sdk).get(1).client(9), "not json");
        peer.accept(Servers.of(sdk).get(1).client(9), "{\"x\":2}");
        assertEquals("Anna 2", out.poll(5, TimeUnit.SECONDS));
    }

    String tryScript(String script) throws Exception {
        data = Files.createTempDirectory("docs");
        try {
            run(script);
            if (shown != null) {
                shown.show(Servers.of(sdk).get(1));
            }
            var commands = java.util.regex.Pattern.compile("command\\(\"([^\"]+)\"").matcher(script);
            while (commands.find()) {
                message("!" + commands.group(1) + " 5 anna", true);
                message("!" + commands.group(1), true);
            }
            Server server = Servers.of(sdk).get(1);
            fire(new PokedEvent(server, server.client(9), "Ben", "hey"));
            fire(new com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent(server.client(9), server.channel(1)));
            fire(new com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent(server, 9, "Ben", "uid", server.channel(1),
                    com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent.Reason.LEFT, "", null));
            CompletableFuture<Void> done = new CompletableFuture<>();
            engine.post(() -> done.complete(null));
            done.get(15, TimeUnit.SECONDS);
            return out.stream().filter(l -> l.startsWith("ERROR")).findFirst().orElse(null);
        } catch (ScriptException e) {
            return e.getMessage();
        } finally {
            stop();
        }
    }
}
