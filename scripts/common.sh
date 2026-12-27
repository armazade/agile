# Sourced by the pipeline scripts. Usage: scripts/<step>.sh [region]
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/scripts/versions.env"
source "$ROOT/scripts/regions/${1:-berlin}.env"
DL="$ROOT/data/dl"; OUT="$ROOT/data/$REGION"; TOOLS="$ROOT/data/tools"
PBF="$DL/$OSM_SNAPSHOT.osm.pbf"
mkdir -p "$DL" "$OUT" "$TOOLS"

fetch_osm() {
  [ -f "$PBF" ] || { curl -fL -o "$PBF.part" "$OSM_URL"; mv "$PBF.part" "$PBF"; }
  [ "$(md5 -q "$PBF")" = "$OSM_MD5" ] || { echo "checksum mismatch: $PBF" >&2; exit 1; }
}
