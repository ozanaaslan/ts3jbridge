# Contributing

Ideas, bug reports and pull requests are welcome.

**Reporting a bug:** say what you did, what happened, and which system and TeamSpeak version you use. Add the
matching lines of `ts3jbridge/logs/latest.log`. Look through them first: logs can contain names, chat messages and
server names.

**Security problems:** please do not open a public issue. Use "Report a vulnerability" on the repository's
Security page.

**Changing code:**

1. [DEVELOPMENT.md](DEVELOPMENT.md) explains the layout and how to build.
2. Add a test for what you change, and run `mvn package -Pdist` and the harness.
3. If you change the API, update `docs/src` and run `java docs/BuildDocs.java`. The tests run every example in it.
4. If people will notice the change, add a line to [CHANGELOG.md](CHANGELOG.md).
5. Do not commit files from TeamSpeak's SDK, and do not add code taken from reverse engineering the client.

Your contribution is under the same licence as the project: GPL 3 or later with the
[permission for TeamSpeak](LICENSE-EXCEPTION.md).
