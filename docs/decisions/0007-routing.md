# Routing

- The route starts where the phone is when it is requested and does not change while the phone
  moves. Following along is turn-by-turn, which is out of scope. A new long-press starts afresh.
- Both ends must be within 1 km of a road. Valhalla's default is 35 km, which would route to
  the city border, without saying so, for a destination outside the map data.
- We fill in Valhalla's bundled default config with Android's JSON parser. The library's own
  `ValhallaConfigFactory` does the same but takes 0.9 s, so the engine loads in 0.35 s, not 1.0 s.
- One engine per process, held by `OfflineMapsApp` and loaded by the first route. Rejected:
  loading it at launch, because the cold start is already at its limit.
- The time comes from Valhalla's default speeds, without traffic.
