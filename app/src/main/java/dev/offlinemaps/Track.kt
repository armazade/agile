package dev.offlinemaps

/** One GPS reading of a ride. [accuracy] is in metres; [screenOn] shows later whether recording worked with the screen off. */
data class Fix(val timeMs: Long, val point: GeoPoint, val accuracy: Float, val speed: Float, val screenOn: Boolean) {
    fun toLine() = "$timeMs,${point.lat},${point.lon},$accuracy,$speed,${if (screenOn) 1 else 0}"

    companion object {
        /** Null for a line that was cut off when the app was killed. */
        fun parse(line: String): Fix? {
            val f = line.split(',')
            if (f.size != 6 || f[5].length != 1) return null
            return Fix(
                f[0].toLongOrNull() ?: return null,
                GeoPoint(f[1].toDoubleOrNull() ?: return null, f[2].toDoubleOrNull() ?: return null),
                f[3].toFloatOrNull() ?: return null,
                f[4].toFloatOrNull() ?: return null,
                f[5] == "1",
            )
        }
    }
}

/** A jump between two readings that are too far apart to know what was ridden in between. */
data class Gap(val meters: Double, val seconds: Double)

/** A recorded ride made ready for matching. Each of [parts] was recorded without a gap. */
data class Track(val parts: List<List<GeoPoint>>, val gaps: List<Gap>) {
    val meters = parts.sumOf { it.meters() }
}

fun List<GeoPoint>.meters() = zipWithNext { a, b -> a.metersTo(b) }.sum()

/**
 * Leaves out inaccurate readings and those that barely moved, and splits where readings are missing.
 * The split matters: the matcher fills any gap below 2 km with a route of its own.
 */
fun trackOf(fixes: List<Fix>): Track {
    val gaps = mutableListOf<Gap>()
    val parts = mutableListOf(mutableListOf<GeoPoint>())
    var last: Fix? = null
    for (fix in fixes) {
        if (fix.accuracy > MAX_ACCURACY_M) continue
        val moved = last?.point?.metersTo(fix.point)
        if (moved != null && moved > MAX_STEP_M) {
            gaps += Gap(moved, (fix.timeMs - last!!.timeMs) / 1000.0)
            parts += mutableListOf<GeoPoint>()
        }
        last = fix
        val part = parts.last()
        if (part.isEmpty() || part.last().metersTo(fix.point) >= MIN_STEP_M) part += fix.point
    }
    return Track(parts.filter { it.size > 1 }, gaps)
}

private const val MAX_ACCURACY_M = 30f
private const val MIN_STEP_M = 5.0
private const val MAX_STEP_M = 100.0 // 12 seconds at 30 km/h
