#!/usr/bin/env bash
# Rebuild assets/helper.jar from an upstream CozyTing APK (AGPL-3.0).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${COZYING_APK:?set COZYING_APK to the CozyTing APK}"
TMP=$(mktemp -d)
unzip -p "$COZYING_APK" classes.dex > "$TMP/classes.dex"
rm -f "$ROOT/assets/helper.jar"
(cd "$TMP" && zip -q -9 "$ROOT/assets/helper.jar" classes.dex)
rm -rf "$TMP"
echo "wrote $ROOT/assets/helper.jar"
