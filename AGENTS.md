# Guide for coding agents

ts3jbridge is a plugin for the TeamSpeak **3** client that loads modules written in Java (`.jar`) or JavaScript
(one `.js` file). First decide which of the two jobs you have.

- **Writing a module:** read the next section. You do not need to touch or build the plugin.
- **Changing the plugin or the SDK:** read "Working on this repository".

## Writing a module

Use JavaScript for commands, small widgets and quick ideas. Use Java for libraries, tests, own sound effects, Swing
windows, or events that have to be cancelled.

**JavaScript**: one file. Copy a file from `examples/js/`.

```js
// @name  Dice
command("dice", (msg, sides = 6) => `You rolled ${1 + Math.floor(Math.random() * sides)}`);
on("poke", e => show(`${e.fromName} poked you: ${e.message}`));
```

It runs on Rhino, not in a browser or Node: no `class`, `async`/`await`, `for (const ...)` (use `let`), rest
parameters, `f(...list)`, `fetch`, `document` or `require`.

**Java**: begin with the project https://github.com/ozanaaslan/ts3jbridge-starter, which builds by itself and has the SDK in it. For a project of
your own: The SDK is in no public Maven repository yet; run
`mvn install -pl ts3jbridge-sdk -am -DskipTests` in this repository once. Rules:

- The main class extends `com.github.ozanaaslan.ts3jbridge.api.module.Module`, is public and has no constructor arguments.
  `module.json` in the root of the jar names it.
- Compile for Java 21. The scope of `ts3jbridge-sdk` is `provided`; never put it into the jar. Other libraries go into the jar.
- Only `com.github.ozanaaslan.ts3jbridge.api.*` is visible to modules.

**Where to look things up:** `ts3jbridge-sdk/src/main/java` (the API with its comments), `docs/src/index.html` (guide and
recipes; do not read the generated `docs/index.html`, it is large), `DEVELOPMENT.md` (the API in short),
`examples/java-showcase` (user interface and events), `examples/effects` (a complete larger module: sound, Swing, settings).
Do not guess names of methods: search the SDK.

**Trying it out:** drop the file onto **Plugins → ts3jbridge → Module Manager…**. On Windows, `preview.cmd my-module.js`
in the plugin folder shows it without TeamSpeak. Errors are in `ts3jbridge/logs/latest.log`. The details in the
Module Manager show how long events and sound of the module take.

### What goes wrong most often

- **Threads.** Event handlers run on TeamSpeak's threads: return quickly, and do network, files and waiting on a thread of your
  own. Touch Swing only on its event thread (`SwingUtilities.invokeLater`).
- **Sound.** Effects run on the audio threads many times a second: no locks, files, logging or new objects there. Copy
  samples if you want to keep them, the array is used again.
- **Results.** What you do on a server returns an `Action` and may fail for lack of permission. Use `onError(...)`, never wait
  for it inside a handler.
- **People.** You only see clients in channels you are subscribed to. Client IDs change with every connection; to recognise
  somebody again, use the unique ID.
- **Cleaning up.** Everything registered through the SDK ends with the module. Threads, processes and sockets of your own have
  to be closed in `onDisable()`.
- **Menus and hotkeys.** Register them in `onEnable()`. TeamSpeak reads them only at its start.
- **Qt.** `withQt(...)` is for experts: no lambdas as slots and none in `QTimer.singleShot`, that crashes TeamSpeak.

### Rules every module should follow

- Never record or transcribe people secretly. Show it, for example with a suffix behind the own name.
- Clone or imitate a voice only if its owner agreed.
- Never log chat messages, what people say, IP addresses, passwords or keys.
- Treat everything from other people (messages, `peers()`, files) as untrusted. Never run it.
- Ask before you connect people directly with each other: they then see each other's IP address.

## Working on this repository

`DEVELOPMENT.md` has the layout and all details. Requirements: JDK 25, CMake 3.20+, Git, a C++17 compiler, Maven 3.9+.

| | Windows | Linux and macOS |
|---|---|---|
| Build and run all tests | `tools\dev.ps1 test` | `tools/dev.sh test` |
| Install into TeamSpeak (has to be closed) | `tools\dev.ps1 plugin` | `tools/dev.sh install` |
| Java only | `mvn package` | `mvn package` |

- **All three systems count.** Anything native or about files needs a version for Windows, Linux and macOS: `native/platform/`
  for C++, `java.nio.file.Path` for Java. File names are case-sensitive on Linux. TeamSpeak 3 is x86_64 everywhere, also on Macs
  with Apple chips. Swing cannot be placed inside TeamSpeak's windows on macOS; it opens in windows of its own there.
- **Never edit generated files** (`*/generated/`, `docs/index.html`). The first are made by `ts3jbridge-codegen` during
  `mvn package`, the second by `java docs/BuildDocs.java`. Commit the result.
- After changing the SDK, update `docs/src`, and the starter project with `tools/update-starter.sh`. The tests run every example in it.
- The API is used by modules of other people: add, but do not rename or remove.
- An exception must never reach TeamSpeak through JNI, and nothing may block its UI thread.
- Add a test for what you change. The Qt tests need an installed TeamSpeak client and are skipped without one.
- TeamSpeak's plugin SDK is downloaded by CMake into `ts3client-pluginsdk-26/`. Never commit it, nor any other file of
  TeamSpeak, and add nothing taken from reverse engineering the client.
- Do not start, stop or replace files of a running TeamSpeak without asking the person you work for.
- The licence is GPL 3 or later with an exception for TeamSpeak. New dependencies have to fit and belong into
  `packaging/licenses/THIRD-PARTY.md`.
