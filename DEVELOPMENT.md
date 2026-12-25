# Development

How ts3jbridge is built, and the API in short. The full guide is [docs/index.html](docs/index.html).

## Layout

| Path | What |
|---|---|
| `CMakeLists.txt`, `native/` | Native plugin (C++17): exports the `ts3plugin_*` functions, starts the JVM, forwards calls both ways |
| `native/platform/` | Per-OS code (library loading, JVM discovery, threads) |
| `native/test/harness.cpp` | Loads the plugin like TS3 does, with fake client functions |
| `native/generated/` | Generated C++: every `ts3plugin_on*` callback export and every TS3Functions JNI binding |
| `ts3jbridge-codegen/` | The generator: reads the SDK headers, writes all `*/generated/` folders on every Maven build |
| `ts3jbridge-sdk/` | The API module authors compile against (`provided` scope); `src/generated` holds SDK enums, `Ts3Functions` and the events |
| `ts3jbridge-runtime/` | Bootstrap, module manager, event bus, `/ts3jbridge` commands |
| `ts3jbridge-js/` | Runs `.js` modules with Mozilla Rhino (MPL 2.0); `examples/js/` has an example |
| `examples/java-showcase/` | Events, menus, docks and panels; part of the package as `example-module.jar` |
| `examples/effects/` | A complete larger module: effect chains for the microphone and the voices of others. Not part of the package; install `target/effects.jar` |
| `ts3jbridge-dist/`, `packaging/` | Builds the `.ts3_plugin` installer with a trimmed Java 25 (LTS) runtime |
| `tools/update-starter.sh` | Puts the current SDK, guide and signing tool into the project ts3jbridge-starter next to this one |
| `tools/Release.java` | For module authors: makes a key, signs jars, writes the description for updates. The project ts3jbridge-starter has a copy |
| `ts3client-pluginsdk-26/` | TeamSpeak's plugin SDK. Not part of this repository: CMake downloads it from [TeamSpeak](https://github.com/teamspeak/ts3client-pluginsdk) |

Installed layout inside the TeamSpeak plugins folder:

```
plugins/
├─ ts3jbridge_win64.dll | ts3jbridge_linux_amd64.so | ts3jbridge_mac.dylib
└─ ts3jbridge/
   ├─ jre-<platform>/   bundled Java runtime
   ├─ lib/              ts3jbridge-sdk.jar, ts3jbridge-runtime.jar
   ├─ modules/          ← drop .jar and .js modules here
   ├─ config/<module>/  per-module data folder
   ├─ logs/             latest.log (Java; earlier.log when it got larger than 10 MB), native.log (plugin)
   └─ jvm.options       JVM flags, optional java.home override
```

## Building

Requirements: a JDK 25 (`JAVA_HOME`), CMake 3.20+, Git, a C++17 compiler, Maven 3.9+.
Run CMake first: it downloads TeamSpeak's plugin SDK. Without the SDK, Maven uses the committed generated code.
In CLion, open the folder and build the `ts3jbridge` target. From a shell:

```
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build --config Release
mvn package -Pdist
```

The installer ends up in `ts3jbridge-dist/target/ts3jbridge-<version>-<platform>.ts3_plugin`.
Options for `mvn package -Pdist`:

* `-Dts3.plugins.dir=<TS3 plugins folder>`: also copies the plugin there (TeamSpeak must be closed).
* `-Dskip.jre=true`: no bundled runtime (then `JAVA_HOME` or `java.home` in `jvm.options` is used).

**With one click (CLion on Windows):** the run configurations in `.run/` build something and copy it into TeamSpeak:
"Install everything", "Install plugin", "Install all modules" (the module Effects), and more under "ts3jbridge single modules".
Those under "ts3jbridge build only" copy nothing; "Build and test everything" also runs all tests. TeamSpeak must be
closed, otherwise they stop and say so. Settings, other modules and `jvm.options` are never overwritten. All of
them use `tools/dev.ps1`, which also works in a terminal, for example `tools\dev.ps1 modules effects`.

**Linux and macOS:** `tools/dev.sh test` builds and tests everything, `tools/dev.sh install` also copies the plugin into
TeamSpeak. On Ubuntu you need `sudo apt install build-essential cmake git maven` and a JDK 25, for example Eclipse Temurin. TeamSpeak 3 exists only for
x86_64, so a Mac with an Apple chip needs a JDK for x86_64, which runs under Rosetta. The bundled Java is made from the JDK
you build with.

Check the build without TeamSpeak:

```
build/out/ts3jbridge_harness ts3jbridge-dist/target/stage/plugins/ts3jbridge_<platform>.<ext>
```

CI (`.github/workflows/build.yml`) builds all three platforms plus an all-platform package. It runs when you start it
(Actions → build → Run workflow) and for version tags, not on every push.

### Releasing

1. In `CHANGELOG.md`, rename "Unreleased" to the version, for example `## 0.1.0`, and commit.
2. Push the tag `v0.1.0`. GitHub builds all systems with that version and makes a **draft** of the release: the installers, the SDK,
   the guide, the module Effects and checksums, with the text from the changelog. If one system fails, there is no draft.
3. Try the files, then publish the draft.
4. Begin the next version: `tools/set-version.sh 0.2.0-SNAPSHOT` and a new "Unreleased" section.

`.github/workflows/docs.yml` publishes `docs/index.html` with GitHub Pages (Settings → Pages → Source: GitHub Actions).

## Writing a module

1. Depend on `com.github.ozanaaslan:ts3jbridge-sdk` with scope `provided`.
2. Extend `com.github.ozanaaslan.ts3jbridge.api.module.Module`.
3. Add `module.json` to the jar root:

```json
{
  "id": "my-module",
  "name": "My Module",
  "version": "1.0.0",
  "main": "com.example.MyModule",
  "depends": [],
  "softDepends": []
}
```

`"autostart": false` (in scripts `// @autostart false`) keeps a module off until the user enables it once.
The examples use it.

```java
public final class MyModule extends Module {
    @Override
    public void onEnable() {
        events().registerListener(this);
    }

    @Subscribe
    public void onConnect(ConnectStatusChangeEvent event) {
        logger().info("Connection {} is now {}", event.connectionId(), event.newStatus());
    }
}
```

`logger().debug(...)` is for the small steps: such messages are kept while "Detailed log" is ticked in the tab "Log" of the
module manager. Changed settings, start times and handlers that hold TeamSpeak up are logged for every module by itself.
Never log what people say, addresses or passwords.

### Servers, channels and clients

`teamSpeak().servers()` gives you objects instead of IDs and flags. They are light handles that
always read the current value:

```java
Server server = teamSpeak().servers().current().orElseThrow();
Client me = server.self();
logger().info("{} is in {}", me.nickname(), String.join(" / ", me.channel().path()));
server.channelAt("Gaming", "Room 1").ifPresent(Channel::join);
server.findClients("alice").forEach(c -> c.sendMessage("Hi!"));
```

The events in `com.github.ozanaaslan.ts3jbridge.api.event.client` carry these objects: `ServerConnectedEvent`,
`ServerDisconnectedEvent`, `ClientJoinedEvent`, `ClientLeftEvent` (left, timed out, kicked or
banned), `ClientMovedEvent`, `MessageReceivedEvent`, `PokedEvent` and `TalkingChangedEvent`.

```java
@Subscribe
public void onMessage(MessageReceivedEvent e) {
    if (!e.isOwn() && e.kind() == MessageReceivedEvent.Kind.PRIVATE && e.text().equals("!ping")) {
        e.reply("pong");
    }
}
```

You only see clients in channels you are subscribed to. To hide a message or poke, cancel the raw
`TextMessageEvent` or `ClientPokeEvent`; the friendly event is still posted.

### Events and SDK calls

Every TeamSpeak callback is an event in `com.github.ozanaaslan.ts3jbridge.api.event.sdk` (`ClientMoveEvent`,
`TextMessageEvent`, ... named after `ts3plugin_onXxxEvent`). Text messages, pokes and server
errors are cancellable. Audio events (`EditPlaybackVoiceDataEvent`, ...) and
`UserLoggingMessageEvent` are opt-in: TeamSpeak only calls into Java while a module
subscribes to exactly that type.

Every client function is available 1:1 through `teamSpeak().sdk()` (`com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Functions`):

```java
Ts3Functions sdk = teamSpeak().sdk();
String server = sdk.getServerVariableAsString(connectionId, VirtualServerProperties.NAME.value());
int[] clients = sdk.getClientList(connectionId);
```

Error codes become `TeamSpeakException`, output pointers become return values, and all SDK
enums are Java enums. The generated code is committed; it is regenerated by every
`mvn package` and CI fails if the committed copy is out of date.

Each module gets its own class loader (it can bundle its own libraries), sees
only `com.github.ozanaaslan.ts3jbridge.api.*` from the runtime, and everything it registers is
removed when it is disabled.

### Right-click menus, hotkeys and the info panel

`hooks()` adds to the places where TeamSpeak itself asks plugins for entries:

```java
hooks().clientMenu("Say hi", client -> client.sendMessage("Hi!"));
hooks().channelMenu("Join quietly", Channel::join);
hooks().hotkey("panic", "Mute everything", this::muteAll);   // the user binds a key in the hotkey settings
hooks().clientInfo(client -> "Seen " + visits(client) + " times");
```

Register menus and hotkeys in `onEnable()`: TeamSpeak reads them once when it loads the plugin, so
entries added while it is running appear after the next start.

### The TeamSpeak window

`ui()` puts Swing content and actions into the client: menus (`menu("Tools")`, `addMenu`),
toolbar buttons, docks, separate windows, and panels embedded in sections of the main window
(`Section.TOOL_BAR`, `STATUS_BAR`, `CHAT_TABS`, `CHAT`, `CHAT_INPUT`, `SERVER_TABS`,
`CHANNEL_TREE`, `INFO_PANEL`). You can also hook into the client's own entries with
`clientAction("Connections", "Disconnect from Current")`.

```java
ui().menu("Tools").addAction("Say hello", () -> show("Hello"));
ui().addToolBarButton("Java", "Show my panel", this::togglePanel);
ui().microphoneMenu().addCheck("Noise cancelling", true, on -> { });   // arrow at the "mute microphone" button
ui().speakerMenu().addCheck("Subtitles", true, on -> { });         // below TeamSpeak's entries at the speaker button
ui().badge(client).show(picture);                                    // a small symbol right behind the name
ui().bubble(client).setText("hello");                                // floats next to somebody in the channel tree; remove() takes it away
ui().embed(Section.CHAT_TABS, Placement.TAB, MyPanel::new).setTitle("Java");
Panel dock = ui().dock("My panel", DockArea.RIGHT, MyPanel::new);
dock.onClosed(() -> logger().info("closed by the user"));
```

Swing content follows TeamSpeak's colours and font, including dark skins and Windows high
contrast, and restyles live when the skin changes (`-Dts3jbridge.laf` in `jvm.options` overrides this).
The module manager is under **Plugins → ts3jbridge → Module Manager…**. If it is not shown properly, **Refresh** (F5) builds it anew; the same menu has **Refresh Module Manager** in case the window stays empty.

`ui().objects()` reaches the client's own Qt objects by class name: listen to their signals, read
properties, call their slots. This covers things the plugin SDK does not report:

```java
ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.SERVER_STATUS_CHANGED,
        e -> logger().info("Server {} has status {}", e.longArg(0), e.intArg(1)));
```

`ui().objects().onObject("QDialog", dialog -> ...)` calls you for every object of a class, including ones
that appear later. `/ts3jbridge survey` records all classes, signals and slots of the running client (names
only, no contents) to `logs/client-survey.txt`.

### Sound: effects, playing and 3D

```java
// Your voice as others hear it; ready-made effects or your own code on the samples
audio().microphone(Effects.robot(60));
audio().microphone(block -> { short[] s = block.samples(); /* change in place */ });

// Others as you hear them
audio().voices(Effects::telephone);
audio().listen((client, block) -> { });   // hear each voice without changing it; copy the samples and return at once
audio().voice(client, Effects.volume(0.3));

// Only you hear this / everybody in your channel hears this
audio().play(server, dataFolder().resolve("bell.wav"), false);
AudioClip horn = AudioClip.load(dataFolder().resolve("horn.wav")).cut(0, 1.5).volume(0.5);
audio().speak(server, horn);
audio().play(server, horn);

// Voices come from different directions
audio().space(server).circle(server.currentChannel().clients(), 2);
```

Effects run on TeamSpeak's audio threads and must be fast. Everything ends with the module. If the
microphone is not sending, `speak` sends only the clip, never what the microphone picks up.

### Changing the client itself

Modules run inside the client's process, so they can also change parts the plugin SDK has no
function for. Everything is undone when the module stops:

```java
ClientObjects client = ui().objects();

// See an event before the client does, and stop it
client.intercept("MainWindow", "Close", e -> e.cancel());

// Change any property of any element, on all windows, also later ones
client.change("QStatusBar", "styleSheet", "background: hotpink");
client.change("QPushButton", "visible", false);

// Read what a list, table or tree shows, and use elements like a person would
client.first("QTreeView").thenAccept(tree -> tree.get().items().thenAccept(rows -> logger().info("{}", rows)));
client.named("okButton").thenAccept(buttons -> buttons.get(0).click());
```

`ClientObject` has the same functions for a single element, plus `type("text")`, `press("Return")` and
`selectItem(...)`. `intercept` handlers run on the UI thread, so they must be quick. Class and property
names are not part of a stable API: a client update can change them.

To find out what exists, open the module manager's **Client objects** tab, select an object, click
**Watch signals** and do something in TeamSpeak; **Copy Java** gives you the matching code. These
objects are internals of the client and can change with a TeamSpeak update.

`withQt(main -> ...)` gives you direct QtJambi access on the UI thread, for anything the API does not
cover (`describe()` prints the widget tree). Inside TeamSpeak, QtJambi has two traps:

- Connect signals to an instance of a named class that implements `QMetaObject.Slot0`/`Slot1`,
  not to a lambda or method reference. QtJambi takes lambdas apart and looks up the capturing
  class from its own class loader, which can't see your module, so the slot silently never fires.
- Never pass a lambda to `QTimer.singleShot`. When it fires, it crashes the client. Schedule on
  a Java thread, then post back to the UI thread with `withQt`.

### Results, commands and other clients

Everything you do on a server, channel or person returns an `Action` with the server's answer:

```java
client.kickFromServer("Bye").onDone(x -> show("Kicked")).onError(e -> show(e.reason() + " " + e.missingPermission()));
server.group("Guest").then(g -> g.add(client));
server.newChannel("Room").topic("Hello").save().then(Channel::join);
commands().add("roll", c -> 1 + new Random().nextInt(c.number(0, 6)));   // !roll 20
peers().onMessage((from, text) -> show(from.nickname() + ": " + text));   // same module, other people's clients
```

There are also `server.bans()`, `channel.files("/")`, `channel.upload(...)` and permissions on groups and people.

### Settings, storage and timers

```java
Setting<String> greeting = settings().text("greeting", "Greeting", "Hello");   // on the module's page in the manager
store().set("visits", store().get("visits", 0) + 1);                          // survives a restart
timers().every(60, () -> logger().info("One more minute"));                   // ends with the module
```

### Widgets in the info area

Small panels where avatars are shown. The function describes what to show and is called again after
every click, and when somebody joins, leaves or moves. Users arrange them with **Plugins → Edit widgets**.

```java
int[] n = {0};
widgets().add("counter", "Counter", server -> column(title("" + n[0]), button("Plus one", () -> n[0]++)));
```

## Documentation

[docs/index.html](docs/index.html) is the full guide: a learning game, both API levels, recipes, a
FAQ and the searchable reference. Open it in a browser. After changing the API or `docs/src`, run
`java docs/BuildDocs.java`. With a folder behind it, that one gets the guide and
the reference as Markdown. `DocsTest` runs or compiles every example in it.

`preview.cmd my-widget.js` in the plugin folder shows a module in a stand-in window without TeamSpeak
(Windows; uses the installed client's Qt).

## JavaScript modules

A module can be one `.js` file. Save this as `modules/hello.js` and press *Reload* in the module
manager (or drop the file onto its window):

```js
command("dice", (msg, sides = 6) => `You rolled ${1 + Math.floor(Math.random() * sides)}`);
on("poke", e => show(`${e.fromName} poked you: ${e.message}`));
```

An optional comment at the top describes it: `// @name`, `@version`, `@author`, `@description`,
`@id`, `@depends`, `@autostart`. [js-example.js](examples/js/js-example.js), [client-tweaks.js](examples/js/client-tweaks.js), [voice-fun.js](examples/js/voice-fun.js), [widgets.js](examples/js/widgets.js), [actions.js](examples/js/actions.js) and [greeter.js](examples/js/greeter.js) show more.

| Function | What it does |
|---|---|
| `show(...)`, `log(...)` | Print to your chat (only you see it) / to the log |
| `command(name, fn)` | `!name a b` in a chat calls `fn(msg, "a", "b")`. Only you can use it, and returned text is shown only to you. With `command(name, {everyone: true}, fn)` others can use it too and get the answer as a message |
| `on(event, fn)` | `message`, `join`, `leave`, `move`, `poke`, `talk`, `connect`, `disconnect`, or any SDK event by class name, e.g. `on("ServerErrorEvent", ...)` |
| `every(seconds, fn)`, `after(seconds, fn)`, `onStop(fn)` | Timers and cleanup |
| `widget(title, {every, id}, fn)` | A panel in the info area: `widget("Dice", w => [w.title(n), w.button("Roll", () => ...)])`. Also `w.text`, `bold`, `small`, `list`, `slider`, `check`, `input`, `bar`, `image`, `line`, `row`, `column` |
| `clientMenu`, `channelMenu`, `menu`, `button`, `hotkey(id, description, fn)` | Entries in right-click menus, the Plugins menu, the toolbar and the hotkey settings |
| `clientInfo(fn)`, `channelInfo(fn)`, `serverInfo(fn)` | Returned text appears in the info panel |
| `onSignal(class, signal, fn)`, `onObject(class, fn)` | The client's own Qt objects, see above |
| `change(class, property, value)` | Changes elements of the client until the module stops |
| `intercept(class, event, fn)` | Sees an event such as `MouseButtonPress`, `KeyPress` or `Close` first; `e.cancel()` stops it |
| `audio.mic(effect, amount)`, `audio.voices(...)`, `audio.voice(client, ...)`, `audio.output(...)` | Effects: `volume`, `robot`, `echo`, `muffled`, `telephone`, `distortion`, `pitch` |
| `audio.play(file, {loop})`, `audio.speak(file)`, `audio.speakTone(hertz, seconds)` | Play a WAV from the module's data folder for you / into your microphone |
| `space.circle(clients, radius)`, `place`, `listenAt`, `look`, `range`, `reset` | Where voices come from |
| `store.get(key, fallback)`, `store.set(key, value)` | Values that survive a restart |
| `server`, `servers`, `me`, `sdk`, `ui`, `module` | The current server, all server tabs, yourself, and the Java API |

- Values are properties (`msg.from.nickname`, `server.clients`), actions are calls
  (`msg.reply("hi")`, `me.moveTo(channel)`). Lists are arrays.
- `on`, `command`, `every` and most others return an object with `stop()`.
- Handlers run one at a time on the script's own thread and are stopped after 10 seconds, so a script
  cannot freeze TeamSpeak. They also cannot cancel events, except in `intercept`; that needs a Java module.
- Errors appear in your chat with file and line.
- Rhino does not know `class`, `async`/`await`, `for (const ...)` (use `let`), rest parameters
  and `f(...list)`.
- A script has the same rights as a Java module, including access to files through Java classes.
  Only install scripts you trust.

## In TeamSpeak

`/ts3jbridge help`, `/ts3jbridge list`, `/ts3jbridge info <module>`, `/ts3jbridge reload`, `/ts3jbridge survey`, `/ts3jbridge diag`.

## Dark design

At every start the plugin writes `ts3jbridge_dark` into TeamSpeak's `styles` folder, made from the files of the installed client
(they are not ours to ship). People choose it under Tools → Options → Design → Theme. While it is chosen, `DarkTheme` puts
`DarkStyle` around the usual Qt style: that one still draws everything, only the colours of its picture are changed, so all
sizes and places stay. Text that was in the chat before the switch keeps its colours. Title bars are dark on Windows only.

## Two people in the preview

Start `com.github.ozanaaslan.ts3jbridge.qt.Preview` twice, with `-Dpreview.link=47811 -Dpreview.me=1 -Dpreview.other=3` and
`-Dpreview.link=47811 -Dpreview.me=3 -Dpreview.other=1`, each with its own `-Djava.io.tmpdir`. They are then two people on
one server, whose modules can talk to each other.
