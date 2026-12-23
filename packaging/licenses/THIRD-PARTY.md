# Third-party software in the TSJava package

TSJava itself is under the GNU GPL, version 3 or later, with an additional permission for TeamSpeak
(`LICENSE` and `LICENSE-EXCEPTION.md`). The package also contains:

| Software | Files | Licence | Source code |
|---|---|---|---|
| OpenJDK runtime (Java 25) | `tsjava/jre-*/` | GPL 2 with Classpath Exception, see `jre-*/legal/` | https://github.com/openjdk/jdk25u |
| QtJambi 5.15 | `tsjava/lib/qt/qtjambi.jar`, `qtjambi-native.jar` | LGPL 2.1 (`LGPL-2.1.txt`) or GPL 3 | https://github.com/OmixVisualization/qtjambi |
| QtJambi 5.15, browser parts | `tsjava/lib/qt/qtjambi-*.jar` | LGPL 2.1 or GPL 3 | https://github.com/OmixVisualization/qtjambi |
| Mozilla Rhino | `tsjava/lib/js/rhino.jar` | MPL 2.0 (`MPL-2.0.txt`) | https://github.com/mozilla/rhino |

The module `direct.jar`, which is not part of this package, contains iroh (MIT or Apache 2.0, https://github.com/n0-computer/iroh-ffi),
Kotlin and kotlinx.coroutines (Apache 2.0) and JNA (LGPL 2.1 or Apache 2.0). `whiteboard.jar` contains Excalidraw and React (MIT).
`video.jar` contains the program FFmpeg with its libraries (LGPL 3, https://ffmpeg.org, built by https://github.com/bytedeco/javacpp-presets)
with OpenH264 (BSD), Opus (BSD) and others.

These files are unchanged. You can replace each of them with your own build.

Not included: TeamSpeak, its plugin SDK, and the Qt libraries that come with the TeamSpeak client.
