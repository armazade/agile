# Search index

- Addresses are a plain table keyed by street and number, not full-text rows. 410,000
  addresses would make short prefixes slow and bury streets and places.
- A street is one row per name and district, joined from its OSM pieces and addresses.
- Every word is matched as a prefix. Words may also match the district or postcode, but one
  must match the name. Postcodes must be complete, or "Torstr 10" would match 10119.
- "castr" also matches as typed, not only as "castrasse", so "Castrop" stays visible.
- Alternative names (`alt_name`, `short_name`, `loc_name`, `official_name`) match like the
  main name, so "kadewe" finds Kaufhaus des Westens. The result shows the main name.
  Rejected: `old_name`, which would lead to renamed streets with no explanation.
- Bus stops, tram stops and taxi stands rank after other places that match equally well. They
  are named after the place they serve, so "kadewe" gave the taxi stand before the store.
- An unknown house number returns the street instead of nothing.
- Same name and type within 300 m is one place: stops are mapped once per platform.
- Objects with no district are left out (3,865). They lie outside the city, where the
  extract cuts off the municipality borders.
- `osmpbf` reads the extract. Rejected: osmpbfreader (WTFPL, more small dependencies).
- `cli` reads `scripts/regions/<name>.env`, so scripts and Rust share one region config.
