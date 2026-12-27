package dev.offlinemaps

enum class TravelMode { WALK, BIKE, CAR }

/** A way from start to destination. [points] is the line to draw. */
data class Route(val points: List<GeoPoint>, val meters: Double, val seconds: Double)

sealed interface RouteResult {
    data class Found(val route: Route) : RouteResult

    /** No way between the two points, or no road near one of them. */
    data object NotFound : RouteResult

    /** The engine or its data is broken. */
    data class Failed(val reason: String) : RouteResult
}

/** The routing engine. Screens use only this, so the engine can be replaced. */
interface Router {
    /** Safe to call from the main thread. */
    suspend fun route(from: GeoPoint, to: GeoPoint, mode: TravelMode): RouteResult
}
