package dev.offlinemaps

import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Explored {
    /** [uncounted] rides could not be matched. */
    data class Found(val districts: List<DistrictScore>, val uncounted: Int) : Explored {
        val meters = districts.sumOf { it.meters }
        val riddenMeters = districts.sumOf { it.riddenMeters }
    }

    /** The list of streets is missing or broken. */
    data class Failed(val reason: String) : Explored
}

/**
 * Works out how much of the region has been ridden. Always starts from the recorded rides. What
 * each one covers is remembered next to it, because matching takes up to a second per ride.
 */
class Explorer(private val rides: RideStore, private val matcher: TrackMatcher, private val streets: Streets) {
    private val oneAtATime = Mutex()

    /** Safe to call from the main thread. If cancelled, the rides matched so far are remembered. */
    suspend fun explored(): Explored = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            try {
                val start = SystemClock.elapsedRealtime()
                val finished = rides.finished()
                val covered = finished.mapNotNull {
                    ensureActive()
                    coverage(it)
                }
                Explored.Found(streets.score(covered), finished.size - covered.size)
                    .also { Log.i(TAG, "${finished.size} rides scored in ${SystemClock.elapsedRealtime() - start} ms") }
            } catch (e: SQLiteException) {
                Log.e(TAG, "cannot read the streets", e)
                Explored.Failed(e.message.orEmpty())
            } catch (e: IOException) {
                Log.e(TAG, "cannot read or write a ride", e)
                Explored.Failed(e.message.orEmpty())
            }
        }
    }

    /** Null if the ride could not be matched. */
    private suspend fun coverage(ride: Ride): Coverage? {
        val version = "${streets.version} $RULES"
        rides.coverage(ride, version)?.let { return it }
        val track = trackOf(rides.read(ride))
        val coverage = if (track.parts.isEmpty()) emptyMap() else when (val result = matcher.match(track)) {
            is MatchResult.Matched -> streets.coverage(result.pieces)
            is MatchResult.Failed -> return null.also { Log.w(TAG, "ride not matched: ${result.reason}") }
        }
        rides.saveCoverage(ride, version, coverage)
        return coverage
    }

    private companion object {
        const val TAG = "Explorer"

        /** Raise this when `trackOf`, the matching or `Streets.coverage` changes, so that every ride is matched again. */
        const val RULES = 1
    }
}
