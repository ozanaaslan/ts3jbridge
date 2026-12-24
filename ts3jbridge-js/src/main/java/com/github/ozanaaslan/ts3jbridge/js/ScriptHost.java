package com.github.ozanaaslan.ts3jbridge.js;

import com.github.ozanaaslan.ts3jbridge.api.TeamSpeak;
import com.github.ozanaaslan.ts3jbridge.api.audio.AudioClip;
import com.github.ozanaaslan.ts3jbridge.api.audio.Effects;
import com.github.ozanaaslan.ts3jbridge.api.audio.LocalSound;
import com.github.ozanaaslan.ts3jbridge.api.audio.Sound;
import com.github.ozanaaslan.ts3jbridge.api.client.Action;
import com.github.ozanaaslan.ts3jbridge.api.client.Client;
import com.github.ozanaaslan.ts3jbridge.api.client.Server;
import com.github.ozanaaslan.ts3jbridge.api.event.Event;
import com.github.ozanaaslan.ts3jbridge.api.event.HighFrequencyEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.Subscription;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientJoinedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientLeftEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ClientMovedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.MessageReceivedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.PokedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerConnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.ServerDisconnectedEvent;
import com.github.ozanaaslan.ts3jbridge.api.event.client.TalkingChangedEvent;
import com.github.ozanaaslan.ts3jbridge.api.module.ModuleContext;
import com.github.ozanaaslan.ts3jbridge.api.settings.Setting;
import com.github.ozanaaslan.ts3jbridge.api.ui.Ui;
import com.github.ozanaaslan.ts3jbridge.api.widget.Element;
import com.github.ozanaaslan.ts3jbridge.api.widget.Widget;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.mozilla.javascript.Function;

/** What {@code api.js} builds the script functions on. Public only because Rhino calls it by reflection. */
public final class ScriptHost {

    /** Short event names; every other event is available under its class name. */
    private static final Map<String, Class<? extends Event>> EVENTS = new TreeMap<>(Map.of(
            "connect", ServerConnectedEvent.class,
            "disconnect", ServerDisconnectedEvent.class,
            "join", ClientJoinedEvent.class,
            "leave", ClientLeftEvent.class,
            "message", MessageReceivedEvent.class,
            "move", ClientMovedEvent.class,
            "poke", PokedEvent.class,
            "talk", TalkingChangedEvent.class));
    private static final List<String> EVENT_PACKAGES = List.of("sdk", "client", "connection");
    /** TeamSpeak's window waits for info texts, so not for long. */
    private static final int INFO_TIMEOUT_MS = 250;

    private final ModuleContext context;
    private final ScriptEngine engine;
    private final List<Function> stopHandlers = new CopyOnWriteArrayList<>();

    ScriptHost(ModuleContext context, ScriptEngine engine) {
        this.context = context;
        this.engine = engine;
    }

    List<Function> stopHandlers() {
        return stopHandlers;
    }

    // ---- values ---------------------------------------------------------------------------

    public String name() {
        return context.descriptor().name();
    }

    public TeamSpeak teamSpeak() {
        return context.teamSpeak();
    }

    public Ui ui() {
        return context.ui();
    }

    public ModuleContext module() {
        return context;
    }

    public Server currentServer() {
        return context.teamSpeak().servers().current().orElse(null);
    }

    public List<Server> servers() {
        return context.teamSpeak().servers().all();
    }

    // ---- output ---------------------------------------------------------------------------

    public void show(String text) {
        context.teamSpeak().printToCurrentTab(text);
    }

    /** A file in the module's folder. */
    public Path file(String name) {
        return context.dataFolder().resolve(name);
    }

    public void log(String text) {
        context.logger().info("{}", text);
    }

    // ---- events ---------------------------------------------------------------------------

    public Subscription on(String name, Function handler) {
        Class<? extends Event> type = eventType(name);
        return context.events().subscribe(type, e -> engine.post(handler, e));
    }

    private static Class<? extends Event> eventType(String name) {
        Class<? extends Event> type = EVENTS.get(name);
        for (String p : EVENT_PACKAGES) {
            if (type == null && name.matches("\\w+")) {
                try {
                    type = Class.forName("com.github.ozanaaslan.ts3jbridge.api.event." + p + "." + name, true, ScriptHost.class.getClassLoader()).asSubclass(Event.class);
                } catch (ClassNotFoundException | ClassCastException | LinkageError e) {
                    // next package; LinkageError: same name in other letter case on Windows
                }
            }
        }
        if (type == null) {
            throw new IllegalArgumentException("Unknown event '" + name + "'. Events: " + String.join(", ", EVENTS.keySet())
                    + ", or the name of an SDK event such as ServerErrorEvent");
        }
        if (HighFrequencyEvent.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException(name + " is sent many times per second and is only available to Java modules");
        }
        return type;
    }

    /** Chat commands: the words after the name become the parameters after the message. */
    public Subscription command(String name, boolean everyone, Function handler) {
        String command = name.startsWith("!") ? name : "!" + name;
        if (command.length() < 2 || !command.equals(command.strip()) || command.contains(" ")) {
            throw new IllegalArgumentException("A command is one word, e.g. command(\"dice\", ...)");
        }
        return context.events().subscribe(MessageReceivedEvent.class, msg -> {
            List<String> words = ScriptEngine.words(msg.text());
            if (words.isEmpty() || !words.get(0).equalsIgnoreCase(command) || !(msg.isOwn() || everyone)) {
                return;
            }
            List<Object> args = new ArrayList<>();
            args.add(msg);
            args.addAll(words.subList(1, words.size()));
            engine.post(() -> {
                Object answer = engine.call(handler, args.toArray());
                if (answer instanceof ActionObject a) {
                    a.action().onError(e -> answer(msg, e.getMessage())); // command("kick", ...) => client.kickFromServer("...")
                } else if (answer != null) {
                    answer(msg, text(answer));
                }
            });
        });
    }

    /** The answer goes to whoever asked: you see it locally, others get a message. */
    private void answer(MessageReceivedEvent msg, String text) {
        if (msg.isOwn()) {
            show("[b]" + name() + ":[/b] " + text);
        } else {
            msg.reply(text);
        }
    }

    // ---- the same module at other people's clients ----------------------------------------------

    public Action<Void> sendToPeers(String json) {
        return context.peers().send(json);
    }

    public Action<Void> sendToServerPeers(String json) {
        return context.peers().sendToServer(server(), json);
    }

    public Action<Void> sendToPeer(Client client, String json) {
        return context.peers().sendTo(client, json);
    }

    public Subscription onPeer(Function f) {
        return context.peers().onMessage((from, json) -> engine.post(f, from, json));
    }

    // ---- time ------------------------------------------------------------------------------

    public Subscription every(double seconds, Function f) {
        return cancel(engine.schedule(f, seconds, true));
    }

    public Subscription after(double seconds, Function f) {
        return cancel(engine.schedule(f, seconds, false));
    }

    private static Subscription cancel(Future<?> future) {
        return () -> future.cancel(false);
    }

    public void onStop(Function f) {
        stopHandlers.add(f);
    }

    // ---- places in the client ----------------------------------------------------------------

    public void menu(String text, Function f) {
        context.ui().pluginsMenu().addAction(text, () -> engine.post(f));
    }

    public void button(String text, String toolTip, Function f) {
        context.ui().addToolBarButton(text, toolTip, () -> engine.post(f));
    }

    public Subscription clientMenu(String text, Function f) {
        return context.hooks().clientMenu(text, c -> engine.post(f, c));
    }

    public Subscription channelMenu(String text, Function f) {
        return context.hooks().channelMenu(text, c -> engine.post(f, c));
    }

    public Subscription hotkey(String id, String description, Function f) {
        return context.hooks().hotkey(id, description, () -> engine.post(f));
    }

    public Subscription clientInfo(Function f) {
        return context.hooks().clientInfo(c -> info(f, c));
    }

    public Subscription channelInfo(Function f) {
        return context.hooks().channelInfo(c -> info(f, c));
    }

    public Subscription serverInfo(Function f) {
        return context.hooks().serverInfo(s -> info(f, s));
    }

    private String info(Function f, Object item) {
        Future<Object> result = engine.post(f, item);
        try {
            Object value = result.get(INFO_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return value == null ? null : text(value);
        } catch (TimeoutException e) {
            result.cancel(false);
            context.logger().warn("Info text skipped: the script took longer than {} ms", INFO_TIMEOUT_MS);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | java.util.concurrent.CancellationException e) {
            return null;
        }
    }

    // ---- the client's own Qt objects ------------------------------------------------------------

    public Subscription onSignal(String className, String signal, Function f) {
        return context.ui().objects().onSignal(className, signal, e -> engine.post(f, e.arguments().toArray()));
    }

    public Subscription onObject(String className, Function f) {
        return context.ui().objects().onObject(className, o -> engine.post(f, o));
    }

    /** Unlike other handlers this one runs right away on the UI thread: the event waits for the answer. */
    public Subscription intercept(String className, String eventType, Function f) {
        return context.ui().objects().intercept(className, eventType, e -> engine.callNow(f, e));
    }

    public Subscription change(String className, String property, Object value) {
        return context.ui().objects().change(className, property, value);
    }

    // ---- sound -------------------------------------------------------------------------------
    // Scripts are too slow for the audio threads, so they pick ready-made effects by name.

    public Subscription microphone(String effect, Double amount) {
        return context.audio().microphone(Effects.named(effect, amount));
    }

    public Subscription voice(Client client, String effect, Double amount) {
        return context.audio().voice(client, Effects.named(effect, amount));
    }

    public Subscription voices(String effect, Double amount) {
        Effects.named(effect, amount); // report a wrong name now, not on the audio thread
        return context.audio().voices(() -> Effects.named(effect, amount));
    }

    public Subscription output(String effect, Double amount) {
        return context.audio().output(Effects.named(effect, amount));
    }

    public LocalSound play(String file, boolean loop) {
        return context.audio().play(server(), context.dataFolder().resolve(file), loop);
    }

    public Sound speak(String file) throws IOException {
        return context.audio().speak(server(), AudioClip.load(context.dataFolder().resolve(file)));
    }

    public Sound speakTone(double hertz, double seconds) {
        return context.audio().speak(server(), AudioClip.tone(hertz, seconds));
    }

    public void place(Client client, double x, double y, double z) {
        context.audio().space(client.server()).place(client, x, y, z);
    }

    public void circle(Client[] clients, double radius) {
        context.audio().space(server()).circle(List.of(clients), radius);
    }

    public void listenAt(double x, double y, double z) {
        context.audio().space(server()).listenAt(x, y, z);
    }

    public void look(double x, double z) {
        context.audio().space(server()).look(x, z);
    }

    public void range(double distance) {
        context.audio().space(server()).volumeByDistance(d -> 1 - d / distance);
    }

    public void resetSpace() {
        context.audio().space(server()).reset();
    }

    private Server server() {
        Server server = currentServer();
        if (server == null) {
            throw new IllegalStateException("Connect to a server first");
        }
        return server;
    }

    // ---- widgets -----------------------------------------------------------------------------

    public Widget widget(String id, String title, double every, Function f) {
        return context.widgets().add(id, title, server -> (Element) engine.await(f, server)).updateEvery(every);
    }

    public Element text(String text, String style) {
        return new Element.Text(text, Element.Style.valueOf(style));
    }

    public Element button(String text, Function f) {
        return Element.button(text, () -> handle(f));
    }

    public Element image(String file, int height) {
        return Element.image(context.dataFolder().resolve(file), height);
    }

    public Element list(String[] items, Function f) {
        return Element.items(List.of(items), f == null ? null : index -> handle(f, items[index], index));
    }

    public Element slider(String label, double min, double max, double value, Function f) {
        return Element.slider(label, min, max, value, v -> handle(f, v));
    }

    public Element check(String label, boolean on, Function f) {
        return Element.check(label, on, v -> handle(f, v));
    }

    public Element choice(String[] options, String chosen, Function f) {
        return Element.choice(List.of(options), chosen, f == null ? null : v -> handle(f, v));
    }

    public Element input(String hint, Function f) {
        return Element.input(hint, t -> handle(f, t));
    }

    public Element bar(String label, double value) {
        return Element.bar(label, value);
    }

    public Element line() {
        return Element.line();
    }

    public Element row(Element[] children) {
        return Element.row(children);
    }

    public Element column(Element[] children) {
        return Element.column(children);
    }

    /** Waits, because the widget is drawn again afterwards. */
    private void handle(Function f, Object... args) {
        try {
            engine.post(f, args).get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | java.util.concurrent.CancellationException e) {
            context.logger().warn("Widget handler did not finish: {}", e.toString());
        }
    }

    // ---- settings --------------------------------------------------------------------------------

    /** The kind follows from the first value: true/false, a number, a text, or one of the options. */
    public Setting<?> setting(String id, String label, Object value, String[] options, Double min, Double max, String help) {
        Setting<?> setting;
        if (options != null) {
            setting = context.settings().choice(id, label, String.valueOf(value), options);
        } else if (value instanceof Boolean b) {
            setting = context.settings().check(id, label, b);
        } else if (value instanceof Number n) {
            setting = context.settings().number(id, label, whole(id, n), whole(id, min == null ? Math.min(0, n.doubleValue()) : min),
                    whole(id, max == null ? Math.max(100, n.doubleValue()) : max));
        } else if (value instanceof CharSequence s) {
            setting = context.settings().text(id, label, s.toString());
        } else {
            throw new IllegalArgumentException("Setting '" + id + "' needs a value: a text, a number, true or false");
        }
        return help.isEmpty() ? setting : setting.help(help);
    }

    @SuppressWarnings("unchecked")
    public void changeSetting(Setting<?> setting, Object value) {
        Object v = setting.get() instanceof Integer && value instanceof Number n ? (Object) whole("number", n)
                : value instanceof CharSequence s ? s.toString() : value;
        if (v == null || v.getClass() != setting.get().getClass()) {
            throw new IllegalArgumentException("This setting cannot become " + value);
        }
        ((Setting<Object>) setting).set(v);
    }

    public void onSetting(Setting<?> setting, Function f) {
        setting.onChange(v -> engine.post(f, v));
    }

    private static int whole(String id, Number n) {
        if (n.doubleValue() != n.intValue()) {
            throw new IllegalArgumentException("Setting '" + id + "' can only be a whole number, not " + n);
        }
        return n.intValue();
    }

    // ---- storage --------------------------------------------------------------------------------

    public String readStore() throws IOException {
        Path file = storeFile();
        return Files.exists(file) ? Files.readString(file) : "{}";
    }

    public void writeStore(String json) throws IOException {
        Path file = storeFile();
        Path temp = file.resolveSibling("store.json.tmp");
        Files.writeString(temp, json);
        Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private Path storeFile() {
        return context.dataFolder().resolve("store.json");
    }

    private static String text(Object value) {
        return org.mozilla.javascript.Context.toString(value);
    }
}
