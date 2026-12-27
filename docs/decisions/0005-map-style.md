# Map style, icons and fonts

- OSM Bright 1.11, because it is made for our tile schema and has a POI icon set. Its design
  is CC-BY 4.0, so the map shows a credit next to the OpenStreetMap one.
- OSM Bright expects one icon per POI class, but 68 classes in the Berlin tiles have none
  (parking, toilets, doctors...). `scripts/build-style.py` maps them to a related icon or a
  plain circle. Unnamed ones are hidden, except toilets, doctors and ATMs.
- Street furniture (gates, bollards, bins, bicycle parking...) is hidden. It is almost half of
  all POIs in the tiles and hides more useful places.
- Glyphs for CJK ideographs and Hangul are left out: MapLibre draws those with the system
  font. This cuts the glyphs from about 100 MB to 15 MB.
- The app fills in the data path and region name when it loads the style.
- Compose BOM 2026.06.01, not the newest: later ones need the Android 37 SDK.
