# Explored streets (E2)

What counts, and the 80%, were changed in `0018-easier-to-collect.md`.

- `cli` writes `streets.db`: rideable streets, cut at junctions, with length and district. A
  piece is divided into slots of about 10 m and counts once 80% of them are ridden, by one ride
  or by several together. Direction does not matter.
- Parallel lines are one street: two carriageways with the same name up to 50 m apart, other lanes
  with the same name up to 30 m, paths up to 25 m from a street. One of them counts, and riding the
  others counts for it. Without this, GPS noise would decide which one was "ridden".
- Rideable: streets, cycleways, tracks, and named service roads. Paths, footways and pedestrian
  streets only if tagged for bikes. That leaves out about 1,200 km of paths without a bicycle tag:
  they are mostly trails and pavements, and would make 100% much harder. Easy to change later.
- Matched lines are compared with ours by position on the same OSM way. Rejected: Valhalla's own
  edges, because they are cut differently and change with every build of the routing tiles.
- What a ride covers is remembered in `<start>.cover` next to it, with the version of `streets.db`.
  It is never exported. When the map or the rules change, every ride is matched again.
- Counting is Kotlin and reads the file with Android's own SQLite, so nothing new runs in Rust on
  the phone.
- The rides screen shows the score. The map and the summary after a ride are E3.
