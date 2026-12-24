# Starter module

Copy this folder anywhere, then:

1. Once: get the SDK into your computer's Maven. In the repository of ts3jbridge, run
   `mvn install -pl ts3jbridge-sdk -am -DskipTests`.
2. Change `groupId` and `artifactId` in `pom.xml`, the package, and `id`, `name` and `main` in `module.json`.
3. Run `mvn package` and drop `target/starter.jar` onto the Module Manager in TeamSpeak. Do the same after every change.

Poke yourself or write `!roll 20` to see it work.
