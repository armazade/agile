#!/usr/bin/env bash
# Builds core/ for the phone and generates its Kotlin bindings into build/rust/.
set -euo pipefail
source "$(dirname "$0")/android-env.sh"; cd "$ROOT"
rm -rf build/rust
cargo ndk -t arm64-v8a -P 29 -o build/rust/jniLibs build --release -p maps_core
cargo run -q -p uniffi-bindgen -- generate build/rust/jniLibs/arm64-v8a/libmaps_core.so \
  --language kotlin --no-format --out-dir build/rust/kotlin
