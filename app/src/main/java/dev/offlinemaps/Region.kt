package dev.offlinemaps

import java.io.File

/** Everything region-specific lives here. Bounds are those of the map tiles. */
data class Region(
    val name: String,
    val displayName: String,
    val center: GeoPoint,
    val southWest: GeoPoint,
    val northEast: GeoPoint,
) {
    fun map(dir: File) = File(dir, "$name.pmtiles")
    fun routing(dir: File) = File(dir, "$name.tar")
    fun search(dir: File) = File(dir, "$name.db")
    fun streets(dir: File) = File(dir, "$name-streets.db")

    operator fun contains(p: GeoPoint) =
        p.lat in southWest.lat..northEast.lat && p.lon in southWest.lon..northEast.lon

    companion object {
        val current = Region(
            name = "berlin",
            displayName = "Berlin",
            center = GeoPoint(52.5170, 13.3889),
            southWest = GeoPoint(52.3345, 13.0828),
            northEast = GeoPoint(52.6783, 13.7623),
        )
    }
}
