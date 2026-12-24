# Changelog

What changed for people who use ts3jbridge or write modules. Every version has a section; the text of a release on GitHub is
taken from here.

## Unreleased

The first version under the name ts3jbridge. The plugin was called TSJava before.

### Added

- **Modules** in JavaScript (one file) and Java, installed, switched and set up in the Module Manager inside TeamSpeak.
- **SDK** (`ts3jbridge-sdk`): events, chat commands, widgets, menus, docks, hotkeys, sound effects, 3D sound, servers, channels,
  groups, permissions, files, messages between clients, and the complete plugin SDK of TeamSpeak.
- **Guide** with a learning game, recipes and a searchable reference, and a preview window without TeamSpeak (Windows).
- **Examples:** six scripts, a Java starter to copy, a showcase and the module Effects.
- **Usage** in the Module Manager: processor time, events, sound, threads, errors and files of each module.
- **Server pages** (`ui().serverPage`): tabs that look and work like a TeamSpeak server, for connections of your own, with
  addresses of your own in the connect dialog and as links in the chat.
- A **dark design** for TeamSpeak, under Tools → Options → Design → Theme.
- `AGENTS.md` for people who let a coding agent write modules, and `tools/dev.sh` for building on Linux and macOS.

### Changed

- The packages are now called `com.github.ozanaaslan.ts3jbridge`. Java modules made for TSJava have to be built again.
- Settings and scripts of TSJava are taken over at the first start. The old files stay.

### Known problems

- Not tried on macOS yet, and on Linux not yet on a server with other people.
- After switching from the dark design back to a light one, the text on the chat tabs is invisible, probably until a restart.
