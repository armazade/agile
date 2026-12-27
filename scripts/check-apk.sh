#!/usr/bin/env bash
# Fails if the built APK breaks a hard rule: network permission or Google services code.
set -euo pipefail
source "$(dirname "$0")/android-env.sh"
APK="${1:-$ROOT/app/build/outputs/apk/debug/app-debug.apk}"
PERMS="$("$ANDROID_HOME/build-tools/36.0.0/aapt2" dump permissions "$APK")"
echo "$PERMS"; fail=0
grep -qE 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE)' <<<"$PERMS" && { echo "FAIL: network permission"; fail=1; }
D="$(mktemp -d)"; trap 'rm -rf "$D"' EXIT
unzip -q "$APK" 'classes*.dex' -d "$D"
BAD="$(cat "$D"/*.dex | strings | grep -oE 'Lcom/google/(android/gms|firebase|android/datatransport)[a-zA-Z/]*|Lcom/(crashlytics|bugsnag)[a-zA-Z/]*|Lio/sentry[a-zA-Z/]*' | sort -u || true)"
[ -n "$BAD" ] && { echo "FAIL: Google services or telemetry classes:"; echo "$BAD"; fail=1; }
[ $fail = 0 ] && echo "OK: no network permission, no Google services, no known telemetry"
exit $fail
