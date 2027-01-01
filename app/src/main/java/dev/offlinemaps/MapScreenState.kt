package dev.offlinemaps

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue

/**
 * What the map screen shows: the search, the rides, the chosen category, the picked place, the destination with its route, and
 * whether the camera follows the phone. Every change goes through a method here, so the rules
 * between them are in one place. Nothing in here needs a phone, so it is tested on the laptop.
 */
@Stable
class MapScreenState {
    var searching by mutableStateOf(false)
        private set

    /** Whether the list of rides is open. */
    var showingRides by mutableStateOf(false)
        private set

    /** The start of the ride whose summary is shown on top of the list. */
    var openRide by mutableStateOf<Long?>(null)
        private set

    /** Whether the menu with the map layers is open. */
    var choosingLayer by mutableStateOf(false)
        private set

    /** The category whose places are on the map. Stays while one of them is picked. */
    var category by mutableStateOf<CategoryOffer?>(null)
        private set

    /** The place being shown, from the search or the map. Stays while a route to it is shown. */
    var place by mutableStateOf<Place?>(null)
        private set

    var destination by mutableStateOf<GeoPoint?>(null)
        private set

    var mode by mutableStateOf(TravelMode.WALK)
        private set

    /** The answer for the current [destination] and [mode]; null while it is being worked out. */
    var result by mutableStateOf<RouteResult?>(null)
        private set

    /** Where the route to the current destination began. Lets the mode change while GPS is lost. */
    var start by mutableStateOf<GeoPoint?>(null)
        private set

    var following by mutableStateOf(false)
        private set

    val pin get() = destination ?: place?.point
    val route get() = (result as? RouteResult.Found)?.route

    /** A destination is set and its route is not there yet. */
    val waiting get() = destination != null && result == null
    val canGoBack get() = searching || showingRides || destination != null || place != null || category != null

    fun openSearch() {
        searching = true
    }

    fun closeSearch() {
        searching = false
    }

    fun openLayers() {
        choosingLayer = true
    }

    fun closeLayers() {
        choosingLayer = false
    }

    /** Also called from outside the app, by the notification of a ride, so anything may be open. */
    fun openRides() {
        searching = false
        choosingLayer = false
        showingRides = true
    }

    fun closeRides() {
        showingRides = false
        openRide = null
    }

    /** Shows what the ride that started at [startMs] added, also right after it ended. */
    fun openRide(startMs: Long) {
        openRides()
        openRide = startMs
    }

    /** Back to the list of rides. */
    fun closeRide() {
        openRide = null
    }

    /**
     * Shows a search result in place of whatever was shown. The caller moves the map there.
     * [of] is the category it was listed under, which stays on the map.
     */
    fun show(found: Place, of: CategoryOffer? = null) {
        searching = false
        routeTo(null)
        following = false
        place = found
        category = of
    }

    /** Shows all places of a category in place of whatever was shown. */
    fun showCategory(offer: CategoryOffer) {
        searching = false
        routeTo(null)
        following = false
        place = null
        category = offer
    }

    /** A place on the map was tapped. Ignored while there is a route, which a stray tap must not close. */
    fun tapped(found: Place) {
        if (destination == null) place = found
    }

    /** A long-press routes to that point and forgets the picked place. */
    fun longPress(point: GeoPoint) {
        place = null
        routeTo(point)
    }

    fun routeToPlace() {
        routeTo(place?.point ?: return)
    }

    fun changeMode(to: TravelMode) {
        if (to == mode) return
        mode = to
        result = null
    }

    /** Back to the place, if there is one. */
    fun closeRoute() = routeTo(null)

    fun closePlace() {
        place = null
    }

    fun clear() {
        place = null
        category = null
        routeTo(null)
    }

    /** One step back: out of the search, the ride or the rides, then off the route, the place and the category. */
    fun back() {
        when {
            searching -> searching = false
            openRide != null -> closeRide()
            showingRides -> closeRides()
            destination != null -> routeTo(null)
            place != null -> place = null
            else -> category = null
        }
    }

    fun follow() {
        following = true
    }

    fun stopFollowing() {
        following = false
    }

    /** The route for the current destination and mode is being worked out from [from]. */
    fun routeStarted(from: GeoPoint) {
        start = from
    }

    /** The router's answer for [to] by [by]. Dropped if the user has moved on since it was asked for. */
    fun routeFinished(to: GeoPoint, by: TravelMode, answer: RouteResult) {
        if (to != destination || by != mode) return
        result = answer
        if (answer is RouteResult.Found) following = false // the map shows the whole route instead
    }

    // The route and its start belong to one destination, so they go when it changes.
    private fun routeTo(point: GeoPoint?) {
        if (point == destination) return
        destination = point
        result = null
        start = null
    }

    companion object {
        /** Keeps what the user chose. The route is worked out again after a restore. */
        val Saver = Saver<MapScreenState, ArrayList<Any?>>(
            save = { s ->
                arrayListOf(
                    s.searching,
                    s.following,
                    s.mode,
                    s.place?.run { arrayListOf(name, kind, district, postcode, point.lat, point.lon, category) },
                    s.destination?.run { doubleArrayOf(lat, lon) },
                    s.showingRides,
                    s.openRide,
                    s.category?.run { arrayListOf(category, area) },
                )
            },
            restore = { saved ->
                MapScreenState().apply {
                    searching = saved[0] as Boolean
                    following = saved[1] as Boolean
                    mode = saved[2] as TravelMode
                    place = (saved[3] as List<*>?)?.let {
                        val point = GeoPoint(it[4] as Double, it[5] as Double)
                        Place(it[0] as String, it[1] as String, it[2] as String, it[3] as String, point, it[6] as Category?)
                    }
                    destination = (saved[4] as DoubleArray?)?.let { GeoPoint(it[0], it[1]) }
                    showingRides = saved[5] as Boolean
                    openRide = saved[6] as Long?
                    category = (saved[7] as List<*>?)?.let { CategoryOffer(it[0] as Category, it[1] as String?) }
                }
            },
        )
    }
}
