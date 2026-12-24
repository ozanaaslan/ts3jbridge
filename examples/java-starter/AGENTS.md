# Guide for coding agents

This is a module for ts3jbridge, a plugin for the TeamSpeak 3 client.

- `mvn package` builds `target/<artifactId>.jar`, which people drop onto the Module Manager in TeamSpeak.
- The main class is named in `src/main/resources/module.json`. Keep both the same after renaming.
- Compile for Java 21. `ts3jbridge-sdk` stays `provided`; other libraries have to go into the jar.
- Do not guess names of methods, look into the SDK: `com.github.ozanaaslan.ts3jbridge.api`.
- Event handlers must return quickly. Sound effects run on audio threads: no locks, files, logging or new objects there.
- Swing only on its event thread. Close threads, processes and sockets of your own in `onDisable()`.
- What you do on a server returns an `Action`; handle `onError(...)`, permissions are often missing.
- Never record people secretly, never log chats, addresses or passwords, and never run what other people send.
