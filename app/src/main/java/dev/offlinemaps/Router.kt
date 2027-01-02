package dev.offlinemaps

import kotlin.math.roundToInt

enum class TravelMode { WALK, BIKE, CAR }

/** What matters more on a bike: staying away from cars, or getting there soon. */
enum class BikeStyle { QUIET, FAST }

/** A way from start to destination. [points] is the line to draw. */
data class Route(val points: List<GeoPoint>, val meters: Double, val seconds: Double) {
    /** As shown: whole minutes, and never zero. */
    val minutes get() = (seconds / 60).roundToInt().coerceAtLeast(1)

    /**
     * How this route differs from [other], worked out from the rounded numbers, or the difference would
     * not fit the totals on the screen.
     */
    fun comparedTo(other: Route) = RouteDifference(minutes - other.minutes, shownMeters(meters) - shownMeters(other.meters))
}

/** Negative is faster, or shorter. */
data class RouteDifference(val minutes: Int, val meters: Int)

/** Distances are shown in steps of 10 m, and of 100 m from 1 km on. */
fun shownMeters(meters: Double): Int {
    val tens = (meters / 10).roundToInt() * 10
    return if (tens < 1000) tens else (meters / 100).roundToInt() * 100
}

sealed interface RouteResult {
    /** The one the engine prefers comes first, then up to two alternatives. Never empty. */
    data class Found(val routes: List<Route>) : RouteResult

    /** No way between the two points, or no road near one of them. */
    data object NotFound : RouteResult

    /** The engine or its data is broken. */
    data class Failed(val reason: String) : RouteResult
}

/** The routing engine. Screens use only this, so the engine can be replaced. */
interface Router {
    /** Safe to call from the main thread. [style] only matters for [TravelMode.BIKE]. */
    suspend fun route(from: GeoPoint, to: GeoPoint, mode: TravelMode, style: BikeStyle): RouteResult
}
