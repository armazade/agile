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

/** Raise this when [trackOf] changes, so that every ride is measured and matched again. */
const val TRACK_RULES = 1

/**
 * Leaves out trains, inaccurate readings and those that barely moved, and splits where readings are
 * missing or a train was. The split matters: the matcher fills any gap below 2 km with a route of its own.
 */
fun trackOf(fixes: List<Fix>): Track {
    val accurate = fixes.filter { it.accuracy <= MAX_ACCURACY_M }
    val trains = trainsIn(accurate)
    val gaps = mutableListOf<Gap>()
    val parts = mutableListOf(mutableListOf<GeoPoint>())
    var last: Fix? = null
    for ((i, fix) in accurate.withIndex()) {
        if (trains.any { i in it }) {
            // Not a gap: it is known what happened here.
            if (last != null) parts += mutableListOf<GeoPoint>()
            last = null
            continue
        }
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

/**
 * Where a ride went on by train, as positions in [fixes]. A train is too fast for a bike for a few
 * seconds, and is left out from the stop before that to the stop after it. Two trains shortly after
 * each other are one, with the station in between. This also finds cars and very fast descents.
 */
private fun trainsIn(fixes: List<Fix>): List<IntRange> {
    val trains = mutableListOf<IntRange>()
    var i = 0
    while (i < fixes.size) {
        if (fixes[i].speed <= MAX_BIKE_SPEED) {
            i++
            continue
        }
        var end = i
        while (end < fixes.lastIndex && fixes[end + 1].speed > MAX_BIKE_SPEED) end++
        if (fixes[end].timeMs - fixes[i].timeMs >= MIN_TRAIN_MS) {
            var start = i
            while (start > 0 && fixes[start].speed >= STOPPED_SPEED) start--
            while (end < fixes.lastIndex && fixes[end].speed >= STOPPED_SPEED) end++
            val before = trains.lastOrNull()
            if (before != null && fixes[start].timeMs - fixes[before.last].timeMs < MAX_CHANGE_MS) {
                trains[trains.lastIndex] = before.first..end
            } else {
                trains += start..end
            }
        }
        i = end + 1
    }
    return trains
}

private const val MAX_ACCURACY_M = 30f
private const val MIN_STEP_M = 5.0
private const val MAX_STEP_M = 100.0 // 12 seconds at 30 km/h
private const val MAX_BIKE_SPEED = 12.5f // in m/s, 45 km/h
private const val STOPPED_SPEED = 1f // in m/s
private const val MIN_TRAIN_MS = 5_000L // a single wrong reading is not a train
private const val MAX_CHANGE_MS = 3 * 60_000L
