package dev.offlinemaps

import android.os.SystemClock
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import maps.core.SearchEngine
import maps.core.SearchException

/** Searches `<region>.db` in [dataDir] with the Rust library in `core/`. Keep one per process: it is never closed. */
class RustPlaceSearch(region: Region, dataDir: File) : PlaceSearch {
    private val index = region.search(dataDir)

    // One search at a time. Those overtaken by the next keystroke are cancelled before they start.
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    // Opened by the first search. If that fails, the next search tries again.
    private val engine by lazy {
        val start = SystemClock.elapsedRealtimeNanos()
        SearchEngine.open(index.path).also { Log.i(TAG, "index opened in ${since(start)} ms") }
    }

    override suspend fun search(query: String, near: GeoPoint): SearchResult = withContext(dispatcher) {
        if (!index.canRead()) return@withContext SearchResult.Failed("${index.name} is missing")
        try {
            val engine = engine
            val start = SystemClock.elapsedRealtimeNanos()
            val places = engine.search(query, near.lat, near.lon, MAX_RESULTS).map {
                Place(it.name, it.kind, it.district, it.postcode, GeoPoint(it.lat, it.lon))
            }
            // Never log what was typed.
            Log.i(TAG, "${query.length} characters, ${places.size} results in ${since(start)} ms")
            SearchResult.Found(places)
        } catch (e: SearchException) {
            Log.e(TAG, "search failed", e)
            SearchResult.Failed(e.message.orEmpty())
        }
    }

    private fun since(start: Long) = "%.1f".format(java.util.Locale.ROOT, (SystemClock.elapsedRealtimeNanos() - start) / 1e6)

    private companion object {
        const val TAG = "Search"
        const val MAX_RESULTS = 20u
    }
}
