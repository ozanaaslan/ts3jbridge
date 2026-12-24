#!/usr/bin/env bash
# Builds the plugin on Linux or macOS, tests it and copies it into TeamSpeak. For Windows there is dev.ps1.
#
#   tools/dev.sh test             builds everything, runs all tests and loads the plugin like TeamSpeak does
#   tools/dev.sh build            only builds; the installer is in ts3jbridge-dist/target
#   tools/dev.sh install          builds and copies the plugin into TeamSpeak
#   tools/dev.sh install effects  the same with modules of examples/ (also: java-starter, java-showcase)
#
# TS3_PLUGINS=<folder> copies somewhere else, for example for TeamSpeak from Flathub:
#   TS3_PLUGINS=~/.var/app/com.teamspeak.TeamSpeak3/.ts3client/plugins tools/dev.sh install
set -euo pipefail
cd "$(dirname "$0")/.."
stop() { echo; echo "$*" >&2; exit 1; }
what=${1:-}; [ $# -gt 0 ] && shift
case "$what" in test|build|install) ;; *) sed -n '2,11s/^# \{0,1\}//p' "$0"; exit 1 ;; esac

case "$(uname -s)" in
    Linux)  platform=linux_amd64; ext=so; client=ts3client_linux; plugins=${TS3_PLUGINS:-$HOME/.ts3client/plugins} ;;
    Darwin) platform=mac; ext=dylib; client=ts3client_mac; plugins=${TS3_PLUGINS:-$HOME/Library/Application Support/TeamSpeak 3/plugins} ;;
    *) stop "This script is for Linux and macOS." ;;
esac
running() { pgrep "$client" >/dev/null 2>&1 || pgrep -x ts3client >/dev/null 2>&1; }

for tool in cmake git mvn; do command -v $tool >/dev/null || stop "$tool was not found. Install it first."; done
if [ -z "${JAVA_HOME:-}" ]; then
    if [ "$platform" = mac ]; then
        JAVA_HOME=$(/usr/libexec/java_home -v 25 -a x86_64 2>/dev/null) || stop "No JDK 25 for x86_64 found. Install one, or set JAVA_HOME."
    else
        javac=$(command -v javac) || stop "No JDK found. Install JDK 25, or set JAVA_HOME."
        JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$javac")")")
    fi
fi
export JAVA_HOME
[ -f "$JAVA_HOME/release" ] || stop "JAVA_HOME is no JDK: $JAVA_HOME"
grep -q 'JAVA_VERSION="25' "$JAVA_HOME/release" || echo "Note: JDK 25 is recommended. The plugin will contain the Java of $JAVA_HOME."
# TeamSpeak 3 exists only for x86_64, also on Macs with Apple chips, and Java inside it has to match.
grep -q 'OS_ARCH="x86_64"' "$JAVA_HOME/release" || stop "TeamSpeak 3 needs Java for x86_64, but $JAVA_HOME is for another processor."
if [ "$what" = install ] && running; then stop "TeamSpeak is running. Close it completely, then try again. Nothing was copied."; fi

[ -f build/CMakeCache.txt ] || cmake -S . -B build -DCMAKE_BUILD_TYPE=Release
cmake --build build --config Release
if [ "$what" = test ]; then mvn -B -ntp -q -T 1C package -Pdist; else mvn -B -ntp -q -T 1C package -Pdist -DskipTests; fi
stage=ts3jbridge-dist/target/stage/plugins

if [ "$what" = test ]; then build/out/ts3jbridge_harness "$stage/ts3jbridge_$platform.$ext"; fi
if [ "$what" = install ]; then
    if running; then stop "TeamSpeak was started in the meantime. Nothing was copied."; fi
    home=$plugins/ts3jbridge
    mkdir -p "$home/modules"
    # These belong to the plugin alone. Settings, modules, jvm.options and logs stay as they are.
    for folder in lib docs licenses "jre-$platform"; do
        rm -rf "${home:?}/$folder"
        cp -R "$stage/ts3jbridge/$folder" "$home/"
    done
    [ -f "$home/jvm.options" ] || cp "$stage/ts3jbridge/jvm.options" "$home/"
    for f in "$stage"/ts3jbridge/modules/*; do [ -e "$home/modules/$(basename "$f")" ] || cp "$f" "$home/modules/"; done
    for name in "$@"; do
        [ -f "examples/$name/pom.xml" ] || stop "There is no module examples/$name."
        cp "examples/$name"/target/*.jar "$home/modules/"
        echo "Copied the module $name"
    done
    cp "$stage/ts3jbridge_$platform.$ext" "$plugins/"
    echo "Installed into $plugins"
    if ls "$plugins"/tsjava_*."$ext" >/dev/null 2>&1; then
        echo "The earlier plugin tsjava is still there. Remove $plugins/tsjava_$platform.$ext, otherwise both run at once."
    fi
fi
echo "Done."
