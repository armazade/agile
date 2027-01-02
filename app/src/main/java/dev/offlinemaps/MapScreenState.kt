package dev.offlinemaps

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue

/**
 * What the map screen shows: the search, the saved places, the rides, the chosen category, the picked place, the destination with its route, and
 * whether the camera follows the phone. Every change goes through a method here, so the rules
 * between them are in one place. Nothing in here needs a phone, so it is tested on the laptop.
 */
@Stable
class MapScreenState {
    var searching by mutableStateOf(false)
        private set

    /** Whether the list of saved places is open. It lies over the search, which it was opened from. */
    var showingSaved by mutableStateOf(false)
        private set

    /** Whether the dialog to save or change what is [toSave] is open. */
    var saving by mutableStateOf(false)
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

    var bikeStyle by mutableStateOf(BikeStyle.QUIET)
        private set

    /** The answer for the current [destination], [mode] and [bikeStyle]; null while it is being worked out. */
    var result by mutableStateOf<RouteResult?>(null)
        private set

    /** Which of [routes] the user wants. Not saved: after a restore they start where the phone is then, and may be others. */
    var chosen by mutableStateOf(0)
        private set

    /** Where the route to the current destination began. Lets the mode change while GPS is lost. */
    var start by mutableStateOf<GeoPoint?>(null)
        private set

    var following by mutableStateOf(false)
        private set

    val pin get() = destination ?: place?.point

    /** What the save button is for: the place, or else the point that was long-pressed, which has no name yet. */
    val toSave get() = place ?: destination?.let { Place("", "", "", "", it) }
    val routes get() = (result as? RouteResult.Found)?.routes.orEmpty()
    val route get() = routes.getOrNull(chosen)

    /** A destination is set and its route is not there yet. */
    val waiting get() = destination != null && result == null
    val canGoBack get() = showingSaved || searching || showingRides || destination != null || place != null || category != null

    fun openSearch() {
        searching = true
    }

    fun closeSearch() {
        searching = false
    }

    fun openSaved() {
        showingSaved = true
    }

    /** Back to the search. */
    fun closeSaved() {
        showingSaved = false
    }

    fun openSaving() {
        saving = toSave != null
    }

    fun closeSaving() {
        saving = false
    }

    /** [from] was saved, changed or deleted and is now [to]. Ignored if the user has moved on to something else. */
    fun placeSaved(from: Place, to: Place) {
        if (toSave != from) return
        saving = false
        place = to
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
        showingSaved = false
        saving = false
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
     * Shows a search result or a saved place in place of whatever was shown. The caller moves the map there.
     * [of] is the category it was listed under, which stays on the map.
     */
    fun show(found: Place, of: CategoryOffer? = null) {
        searching = false
        showingSaved = false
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
        forgetRoutes()
    }

    fun changeBikeStyle(to: BikeStyle) {
        if (to == bikeStyle) return
        bikeStyle = to
        if (mode == TravelMode.BIKE) forgetRoutes()
    }

    /** Takes the route at [index] of [routes]. */
    fun choose(index: Int) {
        if (index in routes.indices) chosen = index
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

    /** One step back: out of the saved places, the search, the ride or the rides, then off the route, the place and the category. */
    fun back() {
        when {
            showingSaved -> closeSaved()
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

    /** The route for the current destination, mode and bike style is being worked out from [from]. */
    fun routeStarted(from: GeoPoint) {
        start = from
    }

    /** The router's answer for [to] by [by] in [style]. Dropped if the user has moved on since it was asked for. */
    fun routeFinished(to: GeoPoint, by: TravelMode, style: BikeStyle, answer: RouteResult) {
        if (to != destination || by != mode || by == TravelMode.BIKE && style != bikeStyle) return
        result = answer
        if (answer is RouteResult.Found) following = false // the map shows the whole route instead
    }

    // The route and its start belong to one destination, so they go when it changes.
    private fun routeTo(point: GeoPoint?) {
        if (point == destination) return
        destination = point
        forgetRoutes()
        start = null
    }

    private fun forgetRoutes() {
        result = null
        chosen = 0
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
                    s.showingSaved,
                    s.saving,
                    s.bikeStyle,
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
                    showingSaved = saved[8] as Boolean
                    saving = saved[9] as Boolean
                    bikeStyle = saved[10] as BikeStyle
                }
            },
        )
    }
}
