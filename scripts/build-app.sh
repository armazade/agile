#!/usr/bin/env bash
# Builds the Rust library and the debug APK, then checks the APK against the hard rules.
set -euo pipefail
"$(dirname "$0")/build-core-android.sh"
source "$(dirname "$0")/android-env.sh"; cd "$ROOT"
./gradlew --console=plain :app:assembleDebug "$@"
scripts/check-apk.sh
