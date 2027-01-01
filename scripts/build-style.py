"""Turns OSM Bright into our offline style and copies the glyphs it needs.

Usage: build-style.py <style.json> <sprite.json> <glyph dir> <output dir> < categories
The categories are what `cli categories` prints: a name and its OSM types per line.
The app fills in {DATA_DIR} and {REGION} when it loads the style.
"""
import json
import pathlib
import shutil
import sys

style_file, sprite_file, glyphs, out = map(pathlib.Path, sys.argv[1:])
style = json.loads(style_file.read_text())
sprite = json.loads(sprite_file.read_text())

style.pop("metadata", None)
style["sources"] = {"openmaptiles": {"type": "vector", "url": "pmtiles://file://{DATA_DIR}/{REGION}.pmtiles"}}
style["sprite"] = "file://{DATA_DIR}/style/sprite"
style["glyphs"] = "file://{DATA_DIR}/style/glyphs/{fontstack}/{range}.pbf"

# OSM Bright expects an icon called <class>_11 for every POI, but its sprite lacks many.
# Street furniture is left out: there is a lot of it and it hides more useful places.
HIDDEN = ["gate", "lift_gate", "bollard", "cycle_barrier", "stile", "sally_port", "waste_basket",
          "recycling", "enclosure", "basin", "brownfield", "bicycle_parking", "motorcycle_parking"]
# Useful even without a name.
ALIASES = {"toilets": "toilet", "doctors": "doctor", "atm": "bank"}
# Shown only with a name, like every class that ends up with the plain circle.
NAMED_ALIASES = {"swimming_pool": "swimming", "water_park": "swimming", "theme_park": "amusement_park",
                 "butcher": "shop", "hairdresser": "shop", "office": "suitcase", "parking": "car",
                 "sports_centre": "pitch"}
own_icon = sorted(n[:-3] for n in sprite if n.endswith("_11"))
aliases = {**ALIASES, **NAMED_ALIASES}
assert all(f"{icon}_11" in sprite for icon in [*aliases.values(), "circle"])
poi_icon = ["match", ["get", "class"], own_icon, ["concat", ["get", "class"], "_11"]]
for poi_class, icon in aliases.items():
    poi_icon += [poi_class, f"{icon}_11"]
poi_icon.append("circle_11")
# The places of our categories get the same icons as in the search. The app draws them.
category_icon = ["match", ["get", "subclass"]]
for name, *kinds in map(str.split, sys.stdin):
    category_icon += [kinds, f"category-{name}"]
assert len(category_icon) > 2, "no categories on standard input"
category_icon.append(poi_icon)

fonts = set()
for layer in style["layers"]:
    layout = layer.get("layout", {})
    fonts.update(layout.get("text-font", []))
    if layout.get("icon-image") == "{class}_11":
        # Stations have no category. They are on the first screen, so they keep the shorter rule.
        layout["icon-image"] = poi_icon if layer["id"] == "poi-railway" else category_icon
        layer["filter"] = ["all", layer["filter"], ["!in", "class", *HIDDEN],
                           ["any", ["has", "name"], ["in", "class", *own_icon, *ALIASES]]]

for font in sorted(fonts):
    (out / "glyphs" / font).mkdir(parents=True)
    for pbf in (glyphs / font).glob("*.pbf"):
        first = int(pbf.stem.split("-")[0])
        # MapLibre draws CJK ideographs and Hangul itself with the system font.
        if not (0x3400 <= first < 0xA000 or 0xAC00 <= first < 0xD700):
            shutil.copy(pbf, out / "glyphs" / font / pbf.name)

text = json.dumps(style, ensure_ascii=False, separators=(",", ":"))
assert "http" not in text and "mapbox://" not in text, "the style must not point at the network"
(out / "style.json").write_text(text)
print(f"{len(style['layers'])} layers, fonts: {', '.join(sorted(fonts))}")
