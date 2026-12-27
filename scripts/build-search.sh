#!/usr/bin/env bash
# Step 3: search.db (streets, addresses and places) with cli/.
source "$(dirname "$0")/common.sh"
fetch_osm
cd "$ROOT"
cargo run --release -p cli -- build-index --region "$REGION"
