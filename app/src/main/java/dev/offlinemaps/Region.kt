package dev.offlinemaps

import java.io.File

/** Everything region-specific lives here. */
data class Region(
    val name: String,
    val centerLat: Double,
    val centerLon: Double,
    val sampleFrom: Pair<Double, Double>,
    val sampleTo: Pair<Double, Double>,
) {
    fun map(dir: File) = File(dir, "$name.pmtiles")
    fun routing(dir: File) = File(dir, "$name.tar")

    companion object {
        val current = Region(
            name = "berlin",
            centerLat = 52.5170, centerLon = 13.3889,
            sampleFrom = 52.5219 to 13.4132, // Alexanderplatz
            sampleTo = 52.5200 to 13.2957, // Schloss Charlottenburg
        )
    }
}
