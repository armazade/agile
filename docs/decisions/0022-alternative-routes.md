# Alternative routes (B4)

- One request asks Valhalla for the route and two alternatives. The first route is the same with and
  without them, and trips up to 9 km, taken here as everyday ones, stay under 200 ms. A 15 km bike
  trip now misses that: 239 (quiet) and 282 ms (fast), 189 before. Accepted. Rejected: showing the first
  route at once and fetching the others after it, which needs two requests and moves the map twice.
  Numbers in `docs/benchmarks.md`.
- "Suggested" is the route Valhalla prefers, which is not always the fastest, mostly for bikes.
  So an alternative can also be "−2 min". The list keeps Valhalla's order.
- The differences are worked out from the rounded totals, so they always fit what is on the screen.
- Quiet is `use_roads` 0 and Fast is 1, the two ends, because values in between change few routes.
  Until now it was Valhalla's default, 0.25. Quiet is the default here. Matching rides does not use it.
- All routes are one source with a property for the chosen one, not a layer each. Nothing is added
  to the cold start, and the dimmed map stays below them.
