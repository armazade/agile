# Ride recording and matching (E0 spike)

- A foreground service of type `location` records the ride. It is started while the app is on
  screen, so Android needs no background location permission. No wake lock.
- Rides are plain CSV in the app's private storage, one flushed line per reading. Not next to
  the map data: a ride shows where someone lives.
- Matching is Valhalla's `trace_attributes`, `bicycle` costing, default settings. Rejected: a
  higher `turn_penalty_factor`. It looked better with 3 synthetic rides and worse with 12.
- We split a ride wherever readings are more than 100 m apart. Valhalla fills any gap below
  2 km with a route of its own, which would light up streets that were never ridden.
- After a break it returns both sides in one list and does not flag the break, so every
  edge is drawn as its own line.
- A button on the map opens the rides. Rejected: a second app icon, which the owner could not
  find in the launcher. The E0 screen itself is throwaway, see
  `0013-ride-recording.md`.
