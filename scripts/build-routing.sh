#!/usr/bin/env bash
# Step 2: <region>.tar (Valhalla routing tile extract) with the pinned image.
source "$(dirname "$0")/common.sh"
fetch_osm
# Tiles are built inside the container's own disk (much faster than the mount);
# only the finished tar is copied out.
docker run --rm -i --entrypoint bash \
  -v "$DL:/in:ro" -v "$OUT:/out" -e PBF="/in/$(basename "$PBF")" -e REGION="$REGION" \
  "$VALHALLA_IMAGE" -s <<'IN'
set -euo pipefail
mkdir -p /tmp/v/tiles && cd /tmp/v
valhalla_build_config --mjolnir-tile-dir /tmp/v/tiles --mjolnir-tile-extract /tmp/v/tiles.tar \
  --mjolnir-admin /tmp/v/admins.sqlite --mjolnir-concurrency "$(nproc)" > valhalla.json
valhalla_build_admins -c valhalla.json "$PBF"
valhalla_build_tiles -c valhalla.json "$PBF"
valhalla_build_extract -c valhalla.json -v
cp tiles.tar "/out/$REGION.tar.part" && mv "/out/$REGION.tar.part" "/out/$REGION.tar"
IN
ls -lh "$OUT/$REGION.tar"
