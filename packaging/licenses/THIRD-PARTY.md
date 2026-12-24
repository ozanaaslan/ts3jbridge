# Third-party software in the ts3jbridge package

ts3jbridge itself is under the GNU GPL, version 3 or later, with an additional permission for TeamSpeak
(`LICENSE` and `LICENSE-EXCEPTION.md`). The package also contains:

| Software | Files | Licence | Source code |
|---|---|---|---|
| OpenJDK runtime (Java 25) | `ts3jbridge/jre-*/` | GPL 2 with Classpath Exception, see `jre-*/legal/` | https://github.com/openjdk/jdk25u |
| QtJambi 5.15 | `ts3jbridge/lib/qt/qtjambi.jar`, `qtjambi-native.jar` | LGPL 2.1 (`LGPL-2.1.txt`) or GPL 3 | https://github.com/OmixVisualization/qtjambi |
| QtJambi 5.15, browser parts | `ts3jbridge/lib/qt/qtjambi-*.jar` | LGPL 2.1 or GPL 3 | https://github.com/OmixVisualization/qtjambi |
| Mozilla Rhino | `ts3jbridge/lib/js/rhino.jar` | MPL 2.0 (`MPL-2.0.txt`) | https://github.com/mozilla/rhino |

These files are unchanged. You can replace each of them with your own build.

Not included: TeamSpeak, its plugin SDK, and the Qt libraries that come with the TeamSpeak client.
