#!/usr/bin/env bash
# Sets the version everywhere: tools/set-version.sh 0.2.0-SNAPSHOT
# The release build on GitHub does this by itself, with the version of the tag.
set -euo pipefail
cd "$(dirname "$0")/.."
new=${1:-}
[[ $new =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.]+)?$ ]] || { echo "Usage: tools/set-version.sh 1.2.3 (or 1.2.3-SNAPSHOT)" >&2; exit 1; }
old=$(sed -n 's/.*<version>\(.*\)<\/version>.*/\1/p' pom.xml | head -1)
export old new
# CMake knows only numbers.
perl -pi -e 's/\Q$ENV{old}\E(?![\w.-])/$ENV{new}/g' $(git ls-files '*pom.xml') docs/src/index.html
perl -pi -e '($n = $ENV{new}) =~ s/-.*//; s/^(project\(ts3jbridge VERSION )[\d.]+/$1$n/' CMakeLists.txt
"${JAVA_HOME:+$JAVA_HOME/bin/}java" docs/BuildDocs.java
echo "$old -> $new"
