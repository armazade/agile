# The lit map (E3)

- One half-transparent dark layer covers the map below its labels, and the ridden streets are drawn on
  top of it, below the route. Rejected: a second, dark style, which would have to be kept in step
  with the first and loaded again on every switch. 40% dark, because at 55% street names were hard to read.
- On by default, with a button on the map that is remembered (both changed in `0017-layer-picker.md`).
  Without `streets.db` the map stays normal.
- Only what counts as explored is lit, so map and percentage always agree. So a half-ridden street stays
  dark, and of two carriageways or a road with a bike path only the line that counts lights up,
  even if the other one was ridden.
- The rides are counted after the map is fully drawn, and the line layer is made only then. Making it empty
  at the start cost about 20 ms of cold start.
- `Explorer` keeps the last result for both the map and the rides screen, so they cannot disagree.
- The summary compares a ride with the rides that started before it, so it stays the same when newer
  ones are added. It opens when a ride ends, also from the notification, or by tapping a ride.
- The E0 check moved from the list into that summary, until it has passed.
- The district list shows all districts, also the untouched ones, to show where there is something new.
