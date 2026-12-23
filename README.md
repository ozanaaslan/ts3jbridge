# TSJava

Write your own modules for the **TeamSpeak 3 client**, in JavaScript or Java. A module can add chat commands,
widgets, menus and sound effects, react to events, manage a server, and even change the client's own window.

```js
// hello.js
command("roll", (msg, sides = 6) => `You rolled ${1 + Math.floor(Math.random() * sides)}`);
on("poke", e => show(`${e.fromName} poked you: ${e.message}`));
```

Drop the file onto the module manager and write `!roll` in a chat. That's all.

![Three widgets in the info area: dice, the people in your channel, and a timer](docs/images/widgets.png)

*Widgets, shown in the preview window that comes with TSJava.*

> TSJava is a community project. It is not made, supported or endorsed by TeamSpeak Systems GmbH.

## What modules can do

- **Chat commands and events:** messages, pokes, joins, moves, talking
- **Widgets:** small panels in the info area that everybody arranges to their liking
- **Client window:** menus, toolbar buttons, docks, tabs, right-click entries, hotkeys
- **Sound:** voice effects, sound clips, voices from different directions
- **Server:** channels, groups, permissions, bans and files, each with a clear answer if something fails
- **Between clients:** send data to the same module at other people's clients
- **Everything else:** the complete TeamSpeak plugin SDK, one to one

## Install

1. Download the `.ts3_plugin` file for your system from the [releases](../../releases).
2. Close TeamSpeak and double-click the file.
3. Start TeamSpeak and open **Plugins → TSJava Module Bridge → Module Manager…** A few examples are included.
   They are switched off until you enable them.

Java is included. TSJava is used on Windows with TeamSpeak 3.6.2. On Linux it was tried in TeamSpeak 3.6.2 on
Ubuntu 24.04, but not yet on a server with other people. The macOS version is built but has not been tried in a
real client. It does not work with the new TeamSpeak client (versions 5 and 6).

> **Only install modules you trust.** A module has the same rights as TeamSpeak itself and can also read your files.

## Write your first module

The [guide](docs/index.html) has a small learning game, recipes, an FAQ and the searchable API reference. Download it
and open it in a browser; it is also in the plugin folder under `tsjava/docs`. The [examples](examples/js) are good to
copy from.

`preview.cmd my-module.js` shows a module in a stand-in window with an invented server, so you can try things
without annoying anybody (Windows).

The same in Java:

```java
public final class Hello extends Module {
    @Override
    public void onEnable() {
        commands().add("roll", c -> 1 + new Random().nextInt(Math.max(1, c.number(0, 6))));
        events().subscribe(PokedEvent.class, e -> show(e.fromName() + " poked you: " + e.message()));
    }
}
```

## Build it yourself

You need a JDK 25, CMake, Git, a C++17 compiler and Maven:

```
cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build --config Release
mvn package -Pdist
```

More in [DEVELOPMENT.md](DEVELOPMENT.md) and [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

[GNU General Public License](LICENSE), version 3 or later, with a [permission to combine it with
TeamSpeak](LICENSE-EXCEPTION.md). Software from others in the package is listed in
[THIRD-PARTY.md](packaging/licenses/THIRD-PARTY.md). TeamSpeak is a trademark of its owner.
