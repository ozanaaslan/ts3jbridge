![ts3jbridge: write your own modules for the TeamSpeak 3 client](docs/images/banner.svg)

**ts3jbridge** is a plugin for the **TeamSpeak 3 client** that loads small programs, called *modules*. A module can add
chat commands, buttons and widgets, react when somebody joins or pokes you, play sounds, change voices and much more.
You write it in **JavaScript** (one file, nothing to build) or in **Java** (with the whole SDK).

[Why](#why-this-exists) · [Install](#install) · [Your first module](#your-first-module-in-two-minutes) · [What is possible](#what-modules-can-do) ·
[Java](#modules-in-java) · [How it works](#how-it-works) · [Build it yourself](#build-it-yourself) · [Questions](#questions)

| Repository | What it is |
|---|---|
| **ts3jbridge** (this one) | The plugin, the SDK, the guide and examples |
| [ts3jbridge-modules](https://github.com/ozanaaslan/ts3jbridge-modules) | Finished modules: Reworked Chat, Video, Soundboard, Whiteboard, Noise Cancelling, Subtitles and more |
| [ts3jbridge-shadow](https://github.com/ozanaaslan/ts3jbridge-shadow) | Private calls, and voice servers of your own, also with Docker |
| [ts3jbridge-starter](https://github.com/ozanaaslan/ts3jbridge-starter) | A project to begin a module of your own in Java |

> This is a community project. It is not made, supported or endorsed by TeamSpeak.

## Why this exists

Imagine you have a small idea for TeamSpeak: a dice command, a button that greets everybody, a panel that shows who is around.
Ten lines of code, you think.

Until now that meant writing a native plugin. You had to learn C++, set up a compiler, build the plugin again for every operating
system, and find your way through an SDK that explains itself mostly with a sample file and its comments. You worked with
pointers, IDs and error codes, had to free memory by hand, and one mistake could take the whole client down. Most small ideas ended
right there.

**With ts3jbridge the idea is ten lines again:**

| | Native plugin | ts3jbridge |
|---|---|---|
| **Language** | C or C++ | JavaScript or Java |
| **To begin** | compiler, headers, project setup | a text editor |
| **Systems** | build it for each one | the same file everywhere |
| **After a change** | build, close TeamSpeak, copy, start | drop the file onto the Module Manager |
| **You work with** | `uint64 serverConnectionHandlerID`, `anyID` | `client.sendMessage("Hi!")` |
| **Documentation** | sample plugin with comments | guide with a learning game, recipes and searchable reference |

And if you need the full power one day, the complete plugin SDK is still there, from Java and JavaScript.

## What it looks like

![The Module Manager with a list of modules, their state and details](docs/images/module-manager.png)

*The Module Manager inside TeamSpeak: install, switch on, set up, see what a module costs, read the log.*

| Effects for your voice | Widgets in the info area |
|---|---|
| ![The module Effects with a filter, a noise gate and an equalizer](docs/images/effects.png) | ![Three widgets: dice, the people in your channel, and a timer](docs/images/widgets.png) |

## Install

| System | State |
|---|---|
| **Windows** | In use with TeamSpeak 3.6.2 |
| **Linux** | Starts and works in TeamSpeak 3.6.2 on Ubuntu 24.04, not yet tried on a server with other people |
| **macOS** | Not yet: the code is prepared, but the plugin still hangs when it starts. Help is welcome |

1. Download the `.ts3_plugin` file for your system from the [releases](../../releases). Java is included.
2. Close TeamSpeak and double-click the file.
3. Start TeamSpeak and open **Plugins → ts3jbridge → Module Manager…**

A few examples are already in the list. They are switched off: select one and click **Enable**.
It does not work with the new TeamSpeak client (versions 5 and 6).

> [!WARNING]
> **Only install modules you trust.** A module has the same rights as TeamSpeak itself and can also read your files.

<details>
<summary>TeamSpeak from Flathub</summary>

**Flathub:** the plugin folder is `~/.var/app/com.teamspeak.TeamSpeak3/.ts3client/plugins`. The `.ts3_plugin` file is a ZIP
file; unpack it into `.ts3client` there.

</details>

## Your first module in two minutes

1. Save this as `hello.js`:

   ```js
   command("roll", (msg, sides = 6) => `You rolled ${1 + Math.floor(Math.random() * sides)}`);
   on("poke", e => show(`${e.fromName} poked you: ${e.message}`));
   ```

2. Drop the file onto the Module Manager.
3. Write `!roll` or `!roll 20` in a chat. Only you see the answer.

That's all. Change the file, drop it again, and the new version replaces the old one.

**A small panel** in the info area takes two more lines:

```js
let n = 0;
widget("Counter", w => [w.title(n), w.button("Plus one", () => n++)]);
```

**Try it without annoying anybody:** on Windows, `preview.cmd my-module.js` in the plugin folder opens a window with an invented
server. Saved files are loaded again by themselves.

## What modules can do

| | For example |
|---|---|
| **Chat and events** | commands such as `!roll`, reactions to messages, pokes, joins, moves and talking |
| **Window** | widgets, menus, toolbar buttons, docks, tabs, right-click entries, hotkeys |
| **Sound** | effects for your voice or that of others, sound clips, voices from different directions |
| **Server** | channels, groups, permissions, bans and files, each with a clear answer if something fails |
| **A place of your own** | tabs that look and work like a TeamSpeak server, web pages in docks, a page over the chat |
| **Between people** | send data to the same module at other people's clients |
| **Everything else** | the complete TeamSpeak plugin SDK, one to one |

**Ready to use:** larger modules such as a soundboard, noise cancelling, video and a new chat are in
[ts3jbridge-modules](https://github.com/ozanaaslan/ts3jbridge-modules), private calls and voice servers of your own in
[ts3jbridge-shadow](https://github.com/ozanaaslan/ts3jbridge-shadow).

**Learn it:** the [guide](docs/index.html) has a small learning game, recipes, an FAQ and a searchable reference. GitHub shows
only its source, so download the file and open it in a browser; it is also in the plugin folder under `ts3jbridge/docs`.

**Copy from these:**

| Example | Shows |
|---|---|
| [examples/js](examples/js) | six short scripts: commands, widgets, voice effects, greeting people, changing the client |
| [ts3jbridge-starter](https://github.com/ozanaaslan/ts3jbridge-starter) | a project for IntelliJ with everything in it: SDK, preview, installing, signing |
| [examples/java-showcase](examples/java-showcase) | menus, docks, panels and events in one Java module |
| [examples/effects](examples/effects) | a complete larger module with sound, a user interface, settings and tests |

## Modules in Java

Take Java if you want to use libraries, write tests, program your own sound effects or build larger windows.

```java
public final class Hello extends Module {
    @Override
    public void onEnable() {
        commands().add("roll", c -> 1 + new Random().nextInt(Math.max(1, c.number(0, 6))));
        events().subscribe(PokedEvent.class, e -> show(e.fromName() + " poked you: " + e.message()));
    }
}
```

1. Clone [ts3jbridge-starter](https://github.com/ozanaaslan/ts3jbridge-starter) and open it in IntelliJ IDEA. The SDK is in it. You need Java 21 or newer.
2. Run **1 Build**, or `mvn package`.
3. Drop the `.jar` from `target` onto the Module Manager.

**With a coding agent:** [AGENTS.md](AGENTS.md) tells it how modules work and what usually goes wrong. The starter has a short
version of it.

**Publish it:** sign your module with your own key and name an address for updates. People click **Check for updates** in the Module
Manager, which only takes files with the same key. There is no central place. The starter does both with one click.

## How it works

```mermaid
flowchart LR
    TS["TeamSpeak 3 client"] <-->|"plugin SDK"| N["Native plugin<br/>(C++)"]
    N <-->|JNI| R["Runtime<br/>(bundled Java 25)"]
    R --> SDK["ts3jbridge-sdk"]
    SDK --> J["Java modules<br/>.jar"]
    SDK --> JS["JavaScript modules<br/>.js"]
```

TeamSpeak loads a small native plugin, which starts Java inside the client. The runtime loads the modules, passes events to them
and cleans up when one is switched off. Every module gets a class loader and a settings folder of its own.

<details>
<summary>What is in which folder</summary>

| Folder | Content |
|---|---|
| `ts3jbridge-sdk` | what modules are written against |
| `ts3jbridge-runtime` | module manager, events, commands |
| `ts3jbridge-qt` | everything in TeamSpeak's window, and the preview |
| `ts3jbridge-js` | runs JavaScript modules |
| `ts3jbridge-codegen` | makes Java and C++ code from TeamSpeak's SDK |
| `ts3jbridge-dist`, `packaging` | make the installer |
| `native` | the C++ part for Windows, Linux and macOS |
| `docs`, `examples`, `tools` | guide, examples, scripts for building |

</details>

## Build it yourself

You need JDK 25, CMake, Git, a C++17 compiler and Maven. TeamSpeak's plugin SDK is downloaded while building.

| | Windows | Linux and macOS |
|---|---|---|
| Build and test everything | `tools\dev.ps1 test` | `tools/dev.sh test` |
| Install into TeamSpeak | `tools\dev.ps1 plugin` | `tools/dev.sh install` |

More about the inside is in [DEVELOPMENT.md](DEVELOPMENT.md), what changed in [CHANGELOG.md](CHANGELOG.md). Ideas, bug reports and pull requests are welcome, see
[CONTRIBUTING.md](CONTRIBUTING.md).

## Questions

<details><summary><b>My module does nothing. Where do I see why?</b></summary>

In the Module Manager: a failed module shows the reason. Details are in the tab **Log** and in `ts3jbridge/logs/latest.log`.
</details>

<details><summary><b>Does a module slow TeamSpeak down?</b></summary>

Select it in the Module Manager. **Usage** shows how much of the processor it takes, how long its events and sound effects last, and
its threads, errors and files. Memory cannot be told apart by module.
</details>

<details><summary><b>How do I know that a module is what its author made?</b></summary>

Its details in the Module Manager show the SHA-256 checksum and the key it is signed with. Compare them with what the author
published. ts3jbridge remembers the key and refuses a version with another one.
</details>

<details><summary><b>Do other people need the plugin too?</b></summary>

No. They can use your commands (with `everyone: true`) and hear your sound effects without it. Only modules that talk to each
other are needed on both sides.
</details>

<details><summary><b>Where are my modules and settings?</b></summary>

In the folder `ts3jbridge` in TeamSpeak's plugins folder: `modules`, `config` and `logs`. On Windows that is
`%APPDATA%\TS3Client\plugins`, on Linux `~/.ts3client/plugins`.
</details>

<details><summary><b>Which JavaScript is possible?</b></summary>

Modern JavaScript with arrow functions and template strings, but without `class`, `async`/`await`, `for (const ...)` and browser
features such as `fetch`. It runs on Mozilla Rhino.
</details>

## Licence

[GNU General Public License](LICENSE), version 3 or later, with a [permission to combine it with
TeamSpeak](LICENSE-EXCEPTION.md). Software from others in the package is listed in
[THIRD-PARTY.md](packaging/licenses/THIRD-PARTY.md).

TeamSpeak is a trademark of TeamSpeak Systems, Java is a registered trademark of Oracle and/or its affiliates. ts3jbridge belongs
to neither of them. TeamSpeak's client and plugin SDK are not part of this repository and stay under their own terms.
