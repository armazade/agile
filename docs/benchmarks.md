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
