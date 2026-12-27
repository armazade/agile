#!/usr/bin/env bash
# Step 1: <region>.pmtiles (OpenMapTiles schema) with Planetiler.
source "$(dirname "$0")/common.sh"
fetch_osm
BIN="$TOOLS/planetiler/planetiler"
if [ ! -x "$BIN" ]; then
  TGZ="$TOOLS/planetiler_darwin_arm64.tar.gz"
  [ -f "$TGZ" ] || curl -fL -o "$TGZ" "https://github.com/onthegomap/planetiler/releases/download/v$PLANETILER_VERSION/planetiler_darwin_arm64.tar.gz"
  echo "$PLANETILER_SHA256  $TGZ" | shasum -a 256 -c -
  mkdir -p "$TOOLS/planetiler"; tar xzf "$TGZ" -C "$TOOLS/planetiler"
fi
"$BIN" openmaptiles --osm-path="$PBF" --download-dir="$ROOT/data/sources" \
  --tmpdir="$ROOT/data/tmp" --memory=4g --force --output="$OUT/$REGION.pmtiles"
