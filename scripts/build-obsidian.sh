#!/usr/bin/env bash
# Builds the Obsidian plugin into obsidian/dist (main.js, manifest.json, styles.css).
# With a path, also copies it there: scripts/build-obsidian.sh ~/vault/.obsidian/plugins/training-tracker
# Nothing updates the plugin by itself: run this when you want a new version.
set -euo pipefail
cd "$(dirname "$0")/.."
(cd parser && ./gradlew -q :training:jsNodeTest :training:jsProductionLibraryDistribution)
(cd obsidian && npm ci --no-audit --no-fund >/dev/null && npm run build --silent)
cp obsidian/manifest.json obsidian/styles.css obsidian/dist/
echo "built obsidian/dist ($(grep '"version"' obsidian/manifest.json | tr -d ' ,'))"
if [[ $# -gt 0 ]]; then
  mkdir -p "$1"
  cp obsidian/dist/main.js obsidian/dist/manifest.json obsidian/dist/styles.css "$1/"
  echo "installed to $1 (reload Obsidian or toggle the plugin)"
fi
