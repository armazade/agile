#!/usr/bin/env bash
# Installs the debug APK and pushes the region data to the attached phone.
source "$(dirname "$0")/common.sh"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"; PKG=dev.offlinemaps
DEST="/sdcard/Android/data/$PKG/files"
adb get-state >/dev/null
adb install -r "$APK"
# Start once so Android creates the app's files directory with the right owner.
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null; adb shell am force-stop "$PKG"
for f in "$REGION.pmtiles" "$REGION.tar"; do adb push --sync "$OUT/$f" "$DEST/$f"; done
adb push --sync "$OUT/search.db" "$DEST/$REGION.db"
adb push --sync "$OUT/streets.db" "$DEST/$REGION-streets.db"
adb push --sync "$ROOT/data/style" "$DEST/" | tail -1
adb shell ls -l "$DEST"
