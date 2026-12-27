package dev.offlinemaps

/** [kind] is "street", "square", "address", or the OpenStreetMap value such as "fast_food". */
data class Place(val name: String, val kind: String, val district: String, val postcode: String, val point: GeoPoint)

sealed interface SearchResult {
    /** Best match first; empty if nothing matches. */
    data class Found(val places: List<Place>) : SearchResult

    /** The engine or its data is broken. */
    data class Failed(val reason: String) : SearchResult
}

/** The search engine. Screens use only this, so the engine can be replaced. */
interface PlaceSearch {
    /**
     * Finds places for what the user has typed so far. Equally good matches are ordered by
     * distance to [near]. Safe to call from the main thread.
     */
    suspend fun search(query: String, near: GeoPoint): SearchResult
}
