# Changelog

What changed for people who use ts3jbridge or write modules. Every version has a section; the text of a release on GitHub is
taken from here.

## 0.1.1

- File dialogs are those of the system now, also on Linux (also for modules: `FilePicker`).
- For developers: a push to `main` with changed code publishes the next version; run configurations to sign, publish and clean up.

## 0.1.0

The first version under the name ts3jbridge.

### Added

- **Modules** in JavaScript (one file) and Java, installed, switched and set up in the Module Manager inside TeamSpeak.
- **SDK** (`ts3jbridge-sdk`): events, chat commands, widgets, menus, docks, hotkeys, sound effects, 3D sound, servers, channels,
  groups, permissions, files, messages between clients, and the complete plugin SDK of TeamSpeak.
- **Guide** with a learning game, recipes and a searchable reference, and a preview window without TeamSpeak (Windows).
- **Examples:** six scripts, a showcase and the module Effects.
- **Usage** in the Module Manager: processor time, events, sound, threads, errors and files of each module.
- **Server pages** (`ui().serverPage`): tabs that look and work like a TeamSpeak server, for connections of your own, with
  addresses of your own in the connect dialog and as links in the chat.
- **Checksums and signatures** of modules, and **updates** from their authors that need the same key. `tools/Release.java` signs them.
- `Look`: the colours, buttons, sliders and lists of the usual modules, for windows of your own.
- A **dark design** for TeamSpeak, under Tools → Options → Design → Theme.
- `AGENTS.md` for people who let a coding agent write modules, and `tools/dev.sh` for building on Linux and macOS.

### Known problems

- No package for macOS yet: the plugin hangs there when it starts. On Linux not yet tried on a server with other people.
- After switching from the dark design back to a light one, the text on the chat tabs is invisible, probably until a restart.
