# Categories

- One table in `core/src/category.rs` maps OSM types to 15 categories with their English and
  German words. It is applied when searching, so changing it needs no new `search.db`.
- A category is offered above the name matches and never replaces them. "coffee fellows" offers
  none, because "fellows" is not a district.
- Two-letter beginnings offer nothing: "ba" could be a bar, a bakery or a bank.
- Toilets, cash machines, drinking water and bike repair stations are indexed without a name,
  unless private. They are not in the full-text index, so name search is unchanged.
- Unnamed places of one type within 30 m are one place, not 300 m as for named ones.
- Category lists show the distance to the map centre. Without it, unnamed places look the same.
- Left out on purpose: hospitals and dentists (not what "doctor" means), late-night shops,
  bike rental, ice cream. A bakery tagged as a café counts only as a café.
- Rejected: the district in the `place_kind` index. It added 3.3 MB to save about 2 ms.
- Icons and colours come with the map categories (B2), so that both use the same ones.
