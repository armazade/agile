# Categories on the map (B2)

- Choosing a category now goes straight to the map. Tapping the search bar there opens the list by
  distance, which used to come first. "Cafés in Kreuzberg" moves the map to show all of them; without a
  district it only moves if no place is in view.
- All places of a category are given to MapLibre once, and it groups them (up to zoom 15). Rejected: asking
  `search.db` for what is in view on every move, which would be slower and more code.
- The dimming is that of the explored map. While a category is shown the explored streets are hidden too.
  The category is hidden while there is a route and comes back after it.
- Icons and colours are in `CategoryLook.kt`. The icons are drawn for this app, so there is no new licence.
  Rejected: merging them into the OSM Bright sprite, which needs an image library on the laptop.
- The map's own places use the same icons. `build-style.py` gets the OSM types from `cli categories`, so the
  table in `core` stays the only one. After a change there, run `build-style.sh` again. The app draws an
  icon when the map first asks for it, so the start does not pay for them.
- Tapping a place on the map uses the name, type and position from the tiles. District and postcode come
  from the nearest place in `search.db` with the same name, or else the nearest of all. About 5% of the
  tile places need the second, and there the postcode is wrong for about 3% and the district for 1%.
- Taps on places are ignored while there is a route, so that a stray one does not close it.
