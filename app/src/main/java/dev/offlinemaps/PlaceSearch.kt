package dev.offlinemaps

/**
 * [kind] is "street", "square", "address", or the OpenStreetMap value such as "fast_food".
 * [name] is empty for useful things that have none, such as most public toilets.
 * [category] is null if the place belongs to none.
 */
data class Place(
    val name: String,
    val kind: String,
    val district: String,
    val postcode: String,
    val point: GeoPoint,
    val category: Category? = null,
) {
    /** For example "Fast food". */
    val kindLabel get() = when (kind) {
        "atm" -> "ATM"
        else -> kind.replace('_', ' ').replace(";", ", ").replaceFirstChar(Char::uppercaseChar)
    }

    /** What to call the place on screen. */
    val title get() = name.ifEmpty { kindLabel }
}

/** Kinds of places people look for. Which places belong to one is up to the search engine. */
enum class Category {
    COFFEE, RESTAURANT, FAST_FOOD, BAR, SUPERMARKET, BAKERY, PHARMACY, DOCTOR, CASH, TOILET, DRINKING_WATER, HOTEL, PARK,
    CULTURE, BIKE,
}

/** All places of a [category], or only those in the district [area]. */
data class CategoryOffer(val category: Category, val area: String? = null)

sealed interface SearchResult {
    /** Best match first; empty if nothing matches. [offers] are the categories that fit what was typed. */
    data class Found(val places: List<Place>, val offers: List<CategoryOffer> = emptyList()) : SearchResult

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

    /** The places of a category that are closest to [near], closest first. Safe to call from the main thread. */
    suspend fun nearby(offer: CategoryOffer, near: GeoPoint): SearchResult

    /** Like [nearby], but without a limit: thousands of places for some categories. */
    suspend fun all(offer: CategoryOffer, near: GeoPoint): SearchResult

    /**
     * Fills in the district, postcode and category of a place tapped on the map. What is not known
     * stays as it is. Safe to call from the main thread.
     */
    suspend fun complete(place: Place): Place

    /**
     * Those of [saved] that fit what the user has typed so far, by their name, the original name or the name of
     * their list. Works without the search data. Safe to call from the main thread.
     */
    suspend fun matching(query: String, saved: List<SavedPlace>): List<SavedPlace>
}
