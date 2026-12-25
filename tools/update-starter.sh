#!/usr/bin/env bash
# Puts the current SDK, guide and signing tool into the project ts3jbridge-starter, which is expected next to this one.
# Run "mvn install" here first. Needs JAVA_HOME; on Windows it runs in Git Bash.
set -euo pipefail
cd "$(dirname "$0")/.."
starter=${1:-../ts3jbridge-starter}
sdk=$(ls -d "$starter"/sdk/com/github/ozanaaslan/ts3jbridge-sdk/*/); version=$(basename "$sdk"); base=${sdk}ts3jbridge-sdk-$version
cp ts3jbridge-sdk/target/ts3jbridge-sdk.jar "$base.jar"
"$JAVA_HOME/bin/jar" --create --file "$base-sources.jar" -C ts3jbridge-sdk/src/main/java . -C ts3jbridge-sdk/src/generated/java .
for f in "$base.jar" "$base-sources.jar" "$base.pom"; do sha1sum < "$f" | cut -d' ' -f1 | tr -d '\n' > "$f.sha1"; done
"$JAVA_HOME/bin/java" docs/BuildDocs.java "$starter/docs"
cp docs/index.html "$starter/docs/guide.html"
cp tools/Release.java "$starter/tools/"
echo "Done. Look at the changes in $starter and commit them."
