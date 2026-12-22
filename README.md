# TSJava – Java modules for the TeamSpeak 3 client

A TeamSpeak 3 client plugin (plugin API 26) that embeds a Java runtime and
loads Java modules (`.jar` files) from a folder, on Windows, Linux and macOS.

## Layout

| Path | What |
|---|---|
| `CMakeLists.txt`, `native/` | Native plugin (C++17): exports the `ts3plugin_*` functions, starts the JVM, forwards calls both ways |
| `native/platform/` | Per-OS code (library loading, JVM discovery, threads) |
| `native/test/harness.cpp` | Loads the plugin like TS3 does, with fake client functions |
| `native/generated/` | Generated C++: every `ts3plugin_on*` callback export and every TS3Functions JNI binding |
| `tsjava-codegen/` | The generator: reads the SDK headers, writes all `*/generated/` folders on every Maven build |
| `tsjava-api/` | The API module authors compile against (`provided` scope); `src/generated` holds SDK enums, `Ts3Functions` and the events |
| `tsjava-runtime/` | Bootstrap, module manager, event bus, `/tsjava` commands |
| `tsjava-example-module/` | Hello-world module, also a template |
| `tsjava-dist/`, `packaging/` | Builds the `.ts3_plugin` installer with a trimmed Java 25 (LTS) runtime |
| `ts3client-pluginsdk-26/` | TeamSpeak plugin SDK headers |

Installed layout inside the TeamSpeak plugins folder:

```
plugins/
├─ tsjava_win64.dll | tsjava_linux_amd64.so | tsjava_mac.dylib
└─ tsjava/
   ├─ jre-<platform>/   bundled Java runtime
   ├─ lib/              tsjava-api.jar, tsjava-runtime.jar
   ├─ modules/          ← drop module jars here
   ├─ config/<module>/  per-module data folder
   ├─ logs/             latest.log (Java), native.log (plugin)
   └─ jvm.options       JVM flags, optional java.home override
```

## Building

Requirements: a JDK 25 (`JAVA_HOME`), CMake 3.20+, a C++17 compiler, Maven 3.9+.
In CLion, open the folder and build the `tsjava` target. From a shell:

```
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build --config Release
mvn package -Pdist
```

The installer ends up in `tsjava-dist/target/tsjava-<version>-<platform>.ts3_plugin`.
Options for `mvn package -Pdist`:

* `-Dts3.plugins.dir=<TS3 plugins folder>`: also copies the plugin there (TeamSpeak must be closed).
* `-Dskip.jre=true`: no bundled runtime (then `JAVA_HOME` or `java.home` in `jvm.options` is used).

Check the build without TeamSpeak:

```
build/out/tsjava_harness tsjava-dist/target/stage/plugins/tsjava_<platform>.<ext>
```

CI (`.github/workflows/build.yml`) builds all three platforms plus an all-platform package.

## Writing a module

1. Depend on `dev.tsjava:tsjava-api` with scope `provided`.
2. Extend `dev.tsjava.api.module.Module`.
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

The events in `dev.tsjava.api.event.client` carry these objects: `ServerConnectedEvent`,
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

Every TeamSpeak callback is an event in `dev.tsjava.api.event.sdk` (`ClientMoveEvent`,
`TextMessageEvent`, ... named after `ts3plugin_onXxxEvent`). Text messages, pokes and server
errors are cancellable. Audio events (`EditPlaybackVoiceDataEvent`, ...) and
`UserLoggingMessageEvent` are opt-in: TeamSpeak only calls into Java while a module
subscribes to exactly that type.

Every client function is available 1:1 through `teamSpeak().sdk()` (`dev.tsjava.api.sdk.Ts3Functions`):

```java
Ts3Functions sdk = teamSpeak().sdk();
String server = sdk.getServerVariableAsString(connectionId, VirtualServerProperties.NAME.value());
int[] clients = sdk.getClientList(connectionId);
```

Error codes become `TeamSpeakException`, output pointers become return values, and all SDK
enums are Java enums. The generated code is committed; it is regenerated by every
`mvn package` and CI fails if the committed copy is out of date.

Each module gets its own class loader (it can bundle its own libraries), sees
only `dev.tsjava.api.*` from the runtime, and everything it registers is
removed when it is disabled.

### The TeamSpeak window

`ui()` puts Swing content and actions into the client: menus (`menu("Tools")`, `addMenu`),
toolbar buttons, docks, separate windows, and panels embedded in sections of the main window
(`Section.TOOL_BAR`, `STATUS_BAR`, `CHAT_TABS`, `CHAT`, `CHAT_INPUT`, `SERVER_TABS`,
`CHANNEL_TREE`, `INFO_PANEL`). You can also hook into the client's own entries with
`clientAction("Connections", "Disconnect from Current")`.

```java
ui().menu("Tools").addAction("Say hello", () -> teamSpeak().printToCurrentTab("Hello"));
ui().addToolBarButton("Java", "Show my panel", this::togglePanel);
ui().embed(Section.CHAT_TABS, Placement.TAB, MyPanel::new).setTitle("Java");
Panel dock = ui().dock("My panel", DockArea.RIGHT, MyPanel::new);
dock.onClosed(() -> logger().info("closed by the user"));
```

Swing content follows TeamSpeak's colours and font, including dark skins and Windows high
contrast, and restyles live when the skin changes (`-Dtsjava.laf` in `jvm.options` overrides this).
The module manager is under **Plugins → TSJava Module Bridge → Module Manager…**.

`ui().objects()` reaches the client's own Qt objects by class name: listen to their signals, read
properties, call their slots. This covers things the plugin SDK does not report:

```java
ui().objects().onSignal(KnownObjects.SERVER_VIEW_MANAGER, KnownObjects.SERVER_STATUS_CHANGED,
        e -> logger().info("Server {} has status {}", e.longArg(0), e.intArg(1)));
```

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

## In TeamSpeak

`/tsjava help`, `/tsjava list`, `/tsjava info <module>`, `/tsjava reload`, `/tsjava diag`.
