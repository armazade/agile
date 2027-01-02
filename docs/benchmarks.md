# Benchmarks

## 2026-12-27, M0 spike, Fairphone 6 (Android 16, BP2A.250805.005)

Debug build, airplane mode on, Wi-Fi off, USB connected. Three cold starts.
One trip only: Alexanderplatz to Schloss Charlottenburg, 20 requests per profile
per run. Data: berlin-261226.

| What | Run 1 | Run 2 | Run 3 | Target |
|---|---|---|---|---|
| onCreate to map fully rendered | 355 ms | 392 ms | 374 ms | cold start < 1.5 s |
| `am start` TotalTime | 389 ms | 393 ms | 380 ms | |
| Valhalla engine load (background) | 1396 ms | 1408 ms | 1440 ms | |
| Walk 8.7 km, median / max | 77 / 137 ms | 78 / 139 ms | 83 / 138 ms | < 200 ms |
| Bike 9.5 km, median / max | 127 / 132 ms | 120 / 128 ms | 126 / 134 ms | < 200 ms |
| Car 9.5 km, median / max | 90 / 96 ms | 89 / 97 ms | 91 / 99 ms | < 200 ms |

The style has no labels or icons yet, so map time will rise in M2. Longer routes
across Berlin are not measured yet.

## 2026-12-27, M2 map with labels, Fairphone 6 (Android 16, BP2A.250805.005)

Debug build with Compose, airplane mode on, Wi-Fi off, USB connected, no location permission.
Three cold starts at zoom 13 in the city centre. Data: berlin-261226.

| What | Run 1 | Run 2 | Run 3 | Target |
|---|---|---|---|---|
| Process start to map fully rendered | 1475 ms | 1475 ms | 1449 ms | < 1.5 s |
| `am start` TotalTime | 695 ms | 721 ms | 733 ms | |

Final M2 build, same conditions: 1403, 1443 and 1446 ms in portrait, and 1588 ms in the one
landscape start, which misses the target.

Barely within the target. Not comparable with M0's first row, which starts at `onCreate`.
A release build is not measured yet.

## 2026-12-27, M1 search, laptop (Apple M4)

`cargo run --release -p cli -- bench`: the 34 queries in `core/tests/queries.txt` typed
letter by letter, 500 keystrokes, 5 rounds. Data: berlin-261226. Two runs.

| What | Run 1 | Run 2 | Target (on device) |
|---|---|---|---|
| Search p50 | 0.18 ms | 0.18 ms | |
| Search p95 | 4.4 ms | 3.9 ms | < 50 ms |
| Search p99 | 8.8 ms | 7.2 ms | |
| Search max | 20 ms | 17 ms | |

Slowest are single letters. Worst input found outside the list: "s 1", 41 ms.
`search.db` is 40.8 MB and takes 4 s to build. Not measured on the phone yet.

### Same day, with alternative names

40 queries, 528 keystrokes, 5 rounds, two runs: p50 0.23 / 0.20 ms, p95 6.1 / 4.9 ms,
p99 11.9 / 8.2 ms, max 27 / 15 ms. `search.db` is 41.2 MB.

## 2026-12-27, M3 routing, Fairphone 6 (Android 16, BP2A.250805.005)

Debug build, airplane mode on, Wi-Fi off, USB connected. Data: berlin-261226. Times include
reading the response. Long trips use a mock GPS position in Kladow.

| What | Time | Target |
|---|---|---|
| Engine load, once per process | 355, 360, 367 ms | |
| Walk 2.9 km, first route in the process | 41, 41, 42 ms | < 200 ms |
| Walk 4.4 / bike 4.8 / car 5.7 km | 93 / 92 / 82 ms | < 200 ms |
| Car 36.9 km across Berlin, 3 runs | 39 to 47 ms | < 200 ms |
| Bike 28.4 km across Berlin, 3 runs | 170 to 177 ms | < 200 ms |
| Walk 25.8 km across Berlin, 4 runs | 377 to 393 ms | **missed** |
| Walk 25.2 km, first route in the process, 3 runs | 1130 to 1152 ms | **missed** |

Walks of everyday length meet the target; walks across the whole city do not.

Cold start with location permission, 6 starts each: M2 build 1447 to 1493 ms (median 1466),
M3 build 1468 to 1494 ms (median 1481) and, repeated, 1457 to 1513 ms (median 1490).
Right at the 1.5 s target.

## 2026-12-27, M4 search in the app, Fairphone 6 (Android 16, BP2A.250805.005)

Debug build with the release Rust library, USB connected, airplane mode off (the app has no
network permission). The 40 queries in `core/tests/queries.txt` typed letter by letter into the
app over `adb`, with ä/ö/ü/ß written as ae/oe/ue/ss: 537 keystrokes, one round, up to 20 results.
Times are from Kotlin calling Rust to the results being Kotlin objects; drawing is not included.
Data: berlin-261226.

| What | Time | Target |
|---|---|---|
| Search p50 | 3.5 ms | |
| Search p95 | 17.9 ms | < 50 ms |
| Search p99 | 26.5 ms | |
| Search max | 48.4 ms | |
| Opening the index, once per process | 30 to 51 ms (4 runs) | |

The slowest are single letters. Cold start, same conditions for both: M3 build 1414 to 1511 ms
(8 starts, median 1469), M4 build 1418 to 1520 ms (10 starts, median 1474). Unchanged within the
noise; 4 of 10 M4 starts and 2 of 8 M3 starts miss the 1.5 s target.

## 2026-12-28, stops ranked last, Fairphone 6 (Android 16, BP2A.250805.005)

Same method and data as the M4 search run above, 537 keystrokes, one round: p50 3.0 ms,
p95 21.2 ms, p99 28.6 ms, max 37.0 ms. Target met (p95 < 50 ms).

## 2026-12-29, B1 categories, laptop (Apple M4)

`cli bench`, the same 40 queries as in M1 with alternative names, 528 keystrokes, 5 rounds, two
runs. Each keystroke now also looks for categories. Data: berlin-261226.

| What | Run 1 | Run 2 | Target (on device) |
|---|---|---|---|
| Search p50 | 0.22 ms | 0.21 ms | |
| Search p95 | 5.1 ms | 5.2 ms | < 50 ms |
| Search p99 | 8.9 ms | 8.3 ms | |
| Search max | 63 ms | 30 ms | |
| Nearest 10 of a category, median / max of all 15 | 0.17 / 2.0 ms | 0.16 / 0.5 ms | |

`search.db` grew from 41.2 to 45.6 MB.

## 2026-12-29, B1 categories, Fairphone 6 (Android 16, BP2A.250805.005)

Same method as the M4 search run, but with airplane mode on. Each time now includes looking for
categories. Categories: each of the 15 opened once, up to 50 places. Data: berlin-261226.

| What | Time | Target |
|---|---|---|
| Search p50 / p95 / p99 / max, 537 keystrokes | 3.0 / 16.5 / 24.8 / 30.6 ms | p95 < 50 ms |
| Opening a category, median / max | 2.4 / 4.0 ms | |

Cold start, 6 starts each, airplane mode off, no location permission: build before B1 1380 to
1427 ms (median 1405), B1 1398 to 1450 ms (median 1419). All within the 1.5 s target.

## 2026-12-31, E0 ride matching with a synthetic ride, Fairphone 6 (Android 16)

Debug build, USB connected, airplane mode off. **Not the E0 check**, which needs a real ride. A
16.1 km bicycle route through Berlin, one reading per second at 4.5 m/s with 5 m of slowly
drifting noise and one 100 s hole. Data: berlin-261226.

| What | Result |
|---|---|
| Matching 2,178 points (after leaving out steps below 5 m), one run | 672 ms |
| Loading the engine, once per process | 383 ms |
| Recording for about 45 s indoors with the screen off | one reading per second, no pause |

Accuracy, laptop, same Valhalla version, 12 noise seeds: missing plus wrong streets 6.7% on average
(worst 10.4%) with 5 m noise, 11.0% (worst 18.2%) with 8 m. Stricter than the E0 check, because a
bike path beside the road counts as wrong here.

Cold start, 7 starts, airplane mode off, with location permission: 1460 to 1553 ms (median 1492).
For comparison, the M3 and M4 builds had medians of 1469 to 1490. 2 of 7 starts miss the 1.5 s target.

## 2026-12-31, E1 ride recording, Fairphone 6 (Android 16)

Debug build, USB connected, indoors, airplane mode off. **Not the E1 check**, which needs a 2-hour
ride and its battery use.

| What | Result |
|---|---|
| Screen off, battery power simulated, light then deep Doze forced, 42 s | one reading per second, longest pause 1 s |
| Screen off, normal charging, 99 s, from Android's own location log | one reading per second, longest pause 1 s |
| App killed while recording in the background, one run | goes on by itself, 4 s between readings |
| Matching a synthetic 2-hour ride, 4,824 points, one run | 797 ms |

Cold start, 8 starts, airplane mode off, with location permission: 1469 to 1555 ms (median 1494).
E0 had 1492, so unchanged. 3 of 8 starts miss the 1.5 s target.

## 2026-12-31, E2 explored score, Fairphone 6 (Android 16) and laptop (Apple M4)

Debug build, USB connected, airplane mode off. **Only synthetic rides**, not a real one: bicycle
routes with one reading per second at 4.5 m/s and slowly drifting noise. Data: berlin-261226.

| What | Result |
|---|---|
| Building `streets.db` (15.3 MB; 7,541 km that count, in 97 districts), laptop | 6 s |
| First score of 3 new rides, 63 km together, one run, with 624 ms for loading the engine | 5.2 s |
| Same 3 rides again, two runs | 126, 149 ms |

Accuracy, laptop, same Valhalla version, 40 routes of 258 km together, against the same routes
without noise. 243 km of them count; the rest is mostly paths without a bicycle tag.

| Noise | Counted, of what should count | Counted but not ridden |
|---|---|---|
| 3 m | 100.0% | 0.1% |
| 5 m | 99.7% | 0.4% |
| 8 m | 99.4% | 0.8% |

A 21 km ride repeated with other noise added 0.13 km (0.7%): pieces that were just below 80% the
first time. The phone gave the same city and district scores as a separate script on the laptop.

Cold start, 8 starts, airplane mode off, with location permission: 1417 to 1530 ms (median 1499).
E1 had 1494, so unchanged within the noise. 4 of 8 starts miss the 1.5 s target.

## 2027-01-01, first real rides, Fairphone 6 (Android 16)

Two rides of 32 and 11 minutes, airplane mode off, in normal use. **Neither the E0 nor the E1 check
passes with these:** both include a train, and the E1 check needs 2 hours with the screen off.
Battery from Android's own charge log (4,300 mAh), so it includes everything else the phone did.

| Battery | Time | Used | Per hour |
|---|---|---|---|
| Recording, screen off | 16 min | 40 mAh | 3.6% |
| Recording, screen on for 13 of 32 min, mostly in other apps | 32 min | 196 mAh | 8.5% |
| App open on screen, not recording | 8 min | 95 mAh | 16% |
| Not recording, screen off | 42 min | 21 mAh | 0.7% |

| Matching | Ride 1 | Ride 2 |
|---|---|---|
| Not matched, whole recording | 58% of 12.2 km | 13% of 1.8 km |
| Not matched, train left out by hand-made rule on the laptop | 9% of 2.3 km | 5% of 1.7 km |

The train also counted for streets: both rides give 3.6 km explored, and 1.9 km without the train.

## 2027-01-01, E2.1 trains left out, Fairphone 6 (Android 16)

The same two real rides, read from the rides screen before and after installing the new build.
The recordings did not change.

| What | Before | After |
|---|---|---|
| Explored, both rides | 3.6 km | 1.9 km |
| Distance of ride 1 | 12.2 km | 2.3 km |
| Distance of ride 2 | 1.8 km | 1.7 km |

## 2027-01-01, E3 the lit map, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off, with location permission. **Only synthetic rides**, in a
copy of the app with another id. Data: berlin-261226.

Cold start, process start to map fully rendered, old and new build in turns, 13 starts each:

| Build | Median | Mean | Range |
|---|---|---|---|
| E2.1 | 1512 ms | 1513 ms | 1483 to 1536 ms |
| E3, map dimmed | 1513 ms | 1524 ms | 1478 to 1569 ms |

Unchanged within the noise. Both medians are just above the 1.5 s target. A first version of E3, which
made the empty line layer at the start, was slower: median 1542 against 1525 ms, 12 starts each.

| After the map is on screen | Time |
|---|---|
| Counting 3 new rides, 20 km together, with loading the engine | 1.4 s |
| Counting 20% of Berlin (1,508 km, 32,062 pieces), already matched, 4 runs | 581 to 602 ms |

Drawing those 1,508 km skipped no frames on the main thread. Panning with them was not measured.

## 2027-01-01, E3.1 layer picker, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off, with location permission, Explored chosen, one
synthetic ride. Cold start, process start to map fully rendered. The builds took turns in the same copy
of the app, 5 starts after each install and a warm-up, 20 starts each:

| Build | Median | Mean | Range |
|---|---|---|---|
| E3, light bulb | 1555 ms | 1553 ms | 1488 to 1604 ms |
| First picker, menu made at the start | 1555 ms | 1561 ms | 1503 to 1694 ms |
| Picker, menu made on the first tap (kept) | 1537 ms | 1547 ms | 1508 to 1608 ms |

Unchanged within the noise of about 20 ms. With 20 more starts each, the first picker was 14 ms slower than
the light bulb on average, also within the noise. All are above the 1.5 s target, and above the 1513 ms
measured for E3 earlier today; the reason is not known.

Compare builds only within one copy of the app. Two copies with different ids differed by 80 to 130 ms,
whichever build was in them.

## 2027-01-01, E2.2 easier to collect, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off. The same two real rides, read from the rides screen.

| Build | Explored | City total | Share |
|---|---|---|---|
| E3.1, 80% of a piece | 1.9 km | 7,541 km | 0.02% |
| New streets, 80% of a piece | 1.9 km | 6,104 km | 0.03% |
| New streets, 50% of a piece | 2.0 km | 6,104 km | 0.03% |

Counting both rides again after the new streets, with loading the engine, one run: 777 ms.

## 2027-01-01, E4 the game, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off. **Only synthetic rides**, in a copy of the app with another
id: 200 rides of one hour, already matched, together 54% of Berlin. Measured with the rides screen open.

| What | Time |
|---|---|
| Counting all rides, before E4, 4 starts | 1744 to 2240 ms |
| Counting all rides, with what each ride added (E4), 4 starts | 1869 to 2015 ms |
| Measuring all 200 rides for the longest one, once per ride, one run | about 8 s |

The distances are remembered after that. Cold start was not measured again.

## 2027-01-01, B2 categories on the map, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off, with location permission. Data: berlin-261226.

Panning, 12 swipes of 350 ms from zoom 13, time between frames as shown on the screen, two runs each:

| Map | Median | p99 | Frames over 34 ms |
|---|---|---|---|
| Plain | 8.3, 8.3 ms | 16.7, 8.3 ms | 3 and 1 of about 690 |
| With 4,773 restaurants | 8.3, 8.3 ms | 16.7, 8.4 ms | 2 and 0 of about 680 |

Reading all 4,773 restaurants from `search.db`, with opening the index, one run: 69 ms. District of a tapped
place, two taps: 5 and 15 ms.

Cold start, process start to map fully rendered, builds in turns, 5 starts after each install and a warm-up.
The phone was warm (thermal status 1) throughout and slowed down to about 2.1 s near the end:

| Build | Before the slowdown | All 20 starts |
|---|---|---|
| E4 | median 1532, mean 1532 ms (15 starts) | median 1531, mean 1563 ms |
| B2 | median 1525, mean 1520 ms (10 starts) | median 1538, mean 1654 ms |

Unchanged within the noise, still above the 1.5 s target. The cut was made after seeing the numbers: the last
two blocks, one of each build, have starts of up to 2.3 s. A first version of B2 was 12 ms (median) to 23 ms
(mean) slower, 16 starts each; its longer icon rule also applied to stations, which are on the first screen.

## 2027-01-02, B3 saved places, Fairphone 6 (Android 16)

Debug builds, USB connected, airplane mode off, with location permission, in a copy of the app with another id.
**200 synthetic saved places**, far more than usual. Data: berlin-261226.

Cold start, process start to map fully rendered, builds in turns, 6 starts after each install and a warm-up,
12 each, thermal status 0 to 1. Unchanged within the noise, still just above the 1.5 s target:

| Build | Median | Mean | Range |
|---|---|---|---|
| B2 | 1507 ms | 1513 ms | 1438 to 1586 ms |
| B3 | 1524 ms | 1518 ms | 1445 to 1563 ms |

Finding the matching ones among the 200, added to each keystroke of the search:

| Version | Time |
|---|---|
| One call into `core` per place, 6 keystrokes | 52 to 73 ms |
| One call for all of them (kept), 15 keystrokes | median 11.0, max 17.9 ms |

`cli bench` on the laptop, one run: p95 5.2 ms. The index search itself did not change.

## 2027-01-02, B4 alternative routes, Fairphone 6 (Android 16)

Debug builds, USB connected, **airplane mode off**, thermal status 0 to 1. Data: berlin-261226. Time for the whole answer, with
up to three routes, including reading it. Median and maximum of 5 requests (3 for the longest trip; Quiet 7 to 10).
"Before" is the B3 build with one route and Valhalla's default for bikes, on the same trips, 5 requests each.

| Trip, by bike | Walk | Bike, quiet | Bike, fast | Car | Target |
|---|---|---|---|---|---|
| 3 km | 14 / 20 ms | 24 / 32 ms | 29 / 34 ms | 23 / 28 ms | < 200 ms |
| 9 km | 134 / 138 ms | 104 / 118 ms | 150 / 154 ms | 100 / 106 ms | < 200 ms |
| 15 km | 186 / 187 ms | 239 / 242 ms, **missed** | 282 / 291 ms, **missed** | 105 / 115 ms | < 200 ms |
| 15 km, before | 165 / 169 ms | 189 / 206 ms | | 70 / 73 ms | |
| 27 km | 266 / 266 ms, **missed** | 428 / 461 ms, **missed** | 434 / 467 ms, **missed** | 92 / 93 ms | < 200 ms |
| 27 km, before | 279 / 306 ms, **missed** | 409 / 443 ms, **missed** | | 69 / 72 ms | |

Long bike trips missed the target before, too: the 170 to 177 ms of M3 were for another trip.

On the laptop, 261 random pairs of 1 to 18 km that have a route: the first route was the same with and without
alternatives every time, and most pairs got two alternatives.

Cold start, process start to map fully rendered, builds in turns, 10 starts each after a warm-up: B3 median 1495 ms,
B4 median 1496 ms (1461 to 1552). Unchanged, right at the 1.5 s target.
