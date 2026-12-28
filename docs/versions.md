# Pinned versions

| What | Version | License | Pinned in |
|---|---|---|---|
| OSM extract | berlin-261226 (Geofabrik) | ODbL | `scripts/regions/berlin.env` (md5) |
| Planetiler | 0.12.0 | Apache-2.0 | `scripts/versions.env` (sha256) |
| Valhalla image | 3.9.2 | MIT | `scripts/versions.env` (digest) |
| Rust | 1.100.1 | MIT/Apache-2.0 | `rust-toolchain.toml` |
| uniffi | 0.33.0 | MPL-2.0 | `Cargo.toml` |
| rusqlite | 0.44.0 (bundled SQLite 3.55.0) | MIT, SQLite public domain | `Cargo.toml` |
| osmpbf (laptop only) | 0.3.8 | MIT/Apache-2.0 | `Cargo.toml` |
| cargo-ndk | 4.1.2 | MIT/Apache-2.0 | here only (`cargo install --locked`) |
| Android Gradle Plugin | 9.5.3 | Apache-2.0 | `app/build.gradle.kts` |
| Gradle | 9.6.0 | Apache-2.0 | `gradle/wrapper` (sha256) |
| JDK (Temurin) | 21.0.13.1+2 | GPL-2.0 with CPE | here only (`data/tools/jdk21`) |
| Android platform / build-tools | 36 / 36.0.0 | Android SDK licence | `app/build.gradle.kts` |
| NDK | 29.0.14206865 | Android SDK licence | `app/build.gradle.kts` |
| Kotlin (built into the Android plugin) and Compose compiler plugin | 2.2.10 | Apache-2.0 | `app/build.gradle.kts` |
| Compose BOM | 2026.06.01 (Compose 1.11.4, Material 3 1.4.0) | Apache-2.0 | `app/build.gradle.kts` |
| activity-compose | 1.13.1 | Apache-2.0 | `app/build.gradle.kts` |
| OSM Bright (style and icons) | 1.11 | BSD-3, design CC-BY 4.0 | `scripts/versions.env` (sha256) |
| openmaptiles/fonts (Noto Sans glyphs) | 2.0 | OFL | `scripts/versions.env` (sha256) |
| MapLibre android-sdk-opengl | 13.8.1 | BSD | `app/build.gradle.kts` |
| valhalla-mobile | 0.6.6 (Valhalla 3.9.2) | MIT | `app/build.gradle.kts` |
| JNA | 5.19.1 | Apache-2.0/LGPL-2.1 | `app/build.gradle.kts` |
| JUnit (laptop tests only; brings Hamcrest 1.3, BSD-3) | 4.13.2 | EPL-1.0 | `app/build.gradle.kts` |

Laptop only, from Homebrew: colima 0.10.3, docker CLI 29.10.2,
android-commandlinetools, android-platform-tools 37.0.3.
