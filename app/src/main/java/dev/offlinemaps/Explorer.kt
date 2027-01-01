package dev.offlinemaps

import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Explored {
    /** [lit] are the lines of all ridden streets. [uncounted] rides could not be matched. */
    data class Found(val districts: List<DistrictScore>, val lit: List<List<GeoPoint>>, val uncounted: Int) : Explored {
        val meters = districts.sumOf { it.meters }
        val riddenMeters = districts.sumOf { it.riddenMeters }
    }

    /** The list of streets is missing or broken. */
    data class Failed(val reason: String) : Explored
}

/** What one ride added to the rides before it. Only has the [districts] that went up. */
data class RideGain(val districts: List<DistrictGain>) {
    val newMeters = districts.sumOf { it.after - it.before }
}

/**
 * Works out how much of the region has been ridden. Always starts from the recorded rides. What
 * each one covers is remembered next to it, because matching takes up to a second per ride.
 */
class Explorer(private val rides: RideStore, private val matcher: TrackMatcher, private val streets: Streets) {
    private val oneAtATime = Mutex()
    private val current = MutableStateFlow<Explored?>(null)

    /** The result of the last [refresh]; null before the first. */
    val explored: StateFlow<Explored?> = current.asStateFlow()

    /** Call this when rides were added or deleted. Safe on the main thread. If cancelled, the rides matched so far are remembered. */
    suspend fun refresh() = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            current.value = try {
                val start = SystemClock.elapsedRealtime()
                val finished = rides.finished()
                val covered = finished.mapNotNull {
                    ensureActive()
                    coverage(it)
                }
                val ridden = streets.ridden(covered)
                Explored.Found(streets.score(ridden), ridden.map { it.shape }, finished.size - covered.size)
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

    /** Null if [ride] could not be counted. Safe to call from the main thread. */
    suspend fun gain(ride: Ride): RideGain? = oneAtATime.withLock {
        withContext(Dispatchers.IO) {
            try {
                val own = coverage(ride) ?: return@withContext null
                val before = rides.finished().filter { it.startMs < ride.startMs }.mapNotNull {
                    ensureActive()
                    coverage(it)
                }
                RideGain(streets.gain(before, own))
            } catch (e: SQLiteException) {
                Log.e(TAG, "cannot read the streets", e)
                null
            } catch (e: IOException) {
                Log.e(TAG, "cannot read or write a ride", e)
                null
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
        const val RULES = 3
    }
}
