#!/usr/bin/env bash
# Step 4: map style, icons and font glyphs, all local. Shared by every region.
source "$(dirname "$0")/common.sh"
STYLE="$ROOT/data/style"; BRIGHT="$TOOLS/osm-bright-$OSM_BRIGHT_VERSION"; GLYPHS="$TOOLS/glyphs-$GLYPHS_VERSION"

# fetch_zip <url> <sha256> <target directory>
fetch_zip() {
  [ -f "$3.zip" ] || { curl -fL -o "$3.zip.part" "$1"; mv "$3.zip.part" "$3.zip"; }
  echo "$2  $3.zip" | shasum -a 256 -c -
  rm -rf "$3"; mkdir -p "$3"; unzip -q "$3.zip" -d "$3"
}
fetch_zip "https://github.com/openmaptiles/osm-bright-gl-style/releases/download/v$OSM_BRIGHT_VERSION/v$OSM_BRIGHT_VERSION.zip" "$OSM_BRIGHT_SHA256" "$BRIGHT"
fetch_zip "https://github.com/openmaptiles/fonts/releases/download/v$GLYPHS_VERSION/noto-sans.zip" "$GLYPHS_SHA256" "$GLYPHS"

rm -rf "$STYLE"; mkdir -p "$STYLE"
cp "$BRIGHT"/sprite*.json "$BRIGHT"/sprite*.png "$STYLE/"
(cd "$ROOT" && cargo run -q -p cli -- categories) | python3 -I "$ROOT/scripts/build-style.py" "$BRIGHT/style-local.json" "$BRIGHT/sprite.json" "$GLYPHS" "$STYLE"
du -sh "$STYLE"
