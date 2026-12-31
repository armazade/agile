#!/usr/bin/env bash
# Step 3b: streets.db (rideable streets, for the explored score) with cli/.
source "$(dirname "$0")/common.sh"
fetch_osm
cd "$ROOT"
cargo run --release -p cli -- build-streets --region "$REGION"
