package dev.offlinemaps

import android.os.SystemClock
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import maps.core.Category as CoreCategory
import maps.core.CategoryOffer as CoreOffer
import maps.core.Place as CorePlace
import maps.core.SearchEngine
import maps.core.SavedText
import maps.core.SearchException
import maps.core.categoryKinds
import maps.core.matching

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

    /** Which category each kind belongs to. */
    private val categories by lazy {
        Category.entries.flatMap { category -> categoryKinds(CoreCategory.valueOf(category.name)).map { it to category } }.toMap()
    }

    // Never log what was typed or chosen.
    override suspend fun search(query: String, near: GeoPoint) = run("${query.length} characters") { engine ->
        val offers = engine.offers(query).map { CategoryOffer(Category.valueOf(it.category.name), it.area) }
        SearchResult.Found(engine.search(query, near.lat, near.lon, MAX_RESULTS).map(::place), offers)
    }

    override suspend fun nearby(offer: CategoryOffer, near: GeoPoint) = nearest(offer, near, MAX_NEARBY)

    override suspend fun all(offer: CategoryOffer, near: GeoPoint) = nearest(offer, near, UInt.MAX_VALUE)

    override suspend fun complete(place: Place): Place {
        val core = CorePlace(place.name, place.kind, place.district, place.postcode, place.point.lat, place.point.lon)
        val result = run("place on the map") { engine -> SearchResult.Found(listOf(place(engine.complete(core)))) }
        return (result as? SearchResult.Found)?.places?.single() ?: place
    }

    override suspend fun matching(query: String, saved: List<SavedPlace>) = withContext(dispatcher) {
        if (query.isBlank()) emptyList()
        else matching(query, saved.map { SavedText(it.searchNames, "${it.place.postcode} ${it.place.district}") }).map { saved[it.toInt()] }
    }

    private suspend fun nearest(offer: CategoryOffer, near: GeoPoint, limit: UInt) = run("category") { engine ->
        val wanted = CoreOffer(CoreCategory.valueOf(offer.category.name), offer.area)
        SearchResult.Found(engine.nearby(wanted, near.lat, near.lon, limit).map(::place))
    }

    private suspend fun run(what: String, ask: (SearchEngine) -> SearchResult.Found): SearchResult = withContext(dispatcher) {
        if (!index.canRead()) return@withContext SearchResult.Failed("${index.name} is missing")
        try {
            val engine = engine
            val start = SystemClock.elapsedRealtimeNanos()
            ask(engine).also { Log.i(TAG, "$what, ${it.places.size} results in ${since(start)} ms") }
        } catch (e: SearchException) {
            Log.e(TAG, "search failed", e)
            SearchResult.Failed(e.message.orEmpty())
        }
    }

    private fun place(found: CorePlace) =
        Place(found.name, found.kind, found.district, found.postcode, GeoPoint(found.lat, found.lon), categories[found.kind])

    private fun since(start: Long) = "%.1f".format(java.util.Locale.ROOT, (SystemClock.elapsedRealtimeNanos() - start) / 1e6)

    private companion object {
        const val TAG = "Search"
        const val MAX_RESULTS = 20u
        const val MAX_NEARBY = 50u
    }
}
