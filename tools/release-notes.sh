#!/usr/bin/env bash
# Prints the section of CHANGELOG.md for a version, or "Unreleased" if it has none yet: tools/release-notes.sh 0.1.0
set -euo pipefail
cd "$(dirname "$0")/.."
section() { awk -v v="$1" '/^## /{on = ($2 == v)} on && !/^## /' CHANGELOG.md; }
notes=$(section "$1"); [ -n "$notes" ] || notes=$(section Unreleased)
printf '%s\n' "$notes"
