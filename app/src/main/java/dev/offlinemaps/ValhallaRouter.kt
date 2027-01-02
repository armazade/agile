package dev.offlinemaps

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.ValhallaException
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Routes, and matches rides to streets, on `<region>.tar` in [dataDir]. Keep one per process: loading the engine is slow and it is never closed. */
class ValhallaRouter(private val context: Context, region: Region, dataDir: File) : Router, TrackMatcher {
    private val tiles = region.routing(dataDir)

    // Loaded by the first route. If that fails, the next route tries again.
    private val engine by lazy {
        timed("engine ready") { Valhalla(writeConfig().path) }
    }

    /** The library's default config with our tiles. Its own ValhallaConfigFactory does the same, but takes 0.9 s. */
    private fun writeConfig(): File {
        val default = checkNotNull(Valhalla::class.java.getResource("/com/valhalla/valhalla/default.json")).readText()
        val config = JSONObject(default)
        config.getJSONObject("mjolnir").put("tile_extract", tiles.path)
        return File(context.filesDir, "valhalla.json").apply { writeText(config.toString()) }
    }

    // Valhalla runs one request at a time and cannot be interrupted, so a cancelled one still finishes.
    override suspend fun route(from: GeoPoint, to: GeoPoint, mode: TravelMode, style: BikeStyle): RouteResult = withContext(Dispatchers.IO) {
        if (!tiles.canRead()) return@withContext RouteResult.Failed("${tiles.name} is missing")
        try {
            val engine = engine
            val what = if (mode == TravelMode.BIKE) "$mode $style" else "$mode"
            val routes = timed("$what routes") { parse(engine.routeRaw(request(from, to, mode, style))) }
            Log.i(TAG, routes.joinToString { "${it.meters.toInt()} m, ${it.seconds.toInt()} s, ${it.points.size} points" })
            RouteResult.Found(routes)
        } catch (e: ValhallaException) {
            // The library gives the error code only as part of the message.
            val code = Regex("code=(-?\\d+)").find(e.message.orEmpty())?.groupValues?.get(1)?.toInt()
            Log.w(TAG, "no route: ${e.message}")
            if (code in NO_ROUTE_CODES) RouteResult.NotFound else RouteResult.Failed(e.message.orEmpty())
        } catch (e: JSONException) {
            Log.e(TAG, "unexpected response", e)
            RouteResult.Failed("unexpected response")
        }
    }

    override suspend fun match(track: Track): MatchResult = withContext(Dispatchers.IO) {
        if (!tiles.canRead()) return@withContext MatchResult.Failed("${tiles.name} is missing")
        val pieces = mutableListOf<MatchedPiece>()
        var missing = 0.0
        var millis = 0L
        var problem: String? = null
        try {
            val engine = engine
            for (part in track.parts.flatMap { it.chunked(MAX_TRACE_POINTS) }.filter { it.size > 1 }) {
                val start = SystemClock.elapsedRealtimeNanos()
                try {
                    val response = JSONObject(engine.traceAttributesRaw(matchRequest(part)))
                    pieces += parsePieces(response)
                    missing += missingMeters(part, response)
                } catch (e: ValhallaException) {
                    Log.w(TAG, "no match for ${part.size} points: ${e.message}")
                    problem = e.message.orEmpty()
                    missing += part.meters()
                }
                millis += (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000
            }
        } catch (e: ValhallaException) {
            return@withContext MatchResult.Failed(e.message.orEmpty())
        } catch (e: JSONException) {
            Log.e(TAG, "unexpected response", e)
            return@withContext MatchResult.Failed("unexpected response")
        }
        if (pieces.isEmpty()) return@withContext MatchResult.Failed(problem ?: "the ride is too short")
        Log.i(TAG, "matched ${track.parts.sumOf { it.size }} points in $millis ms")
        MatchResult.Matched(pieces, missing, millis)
    }

    private fun matchRequest(part: List<GeoPoint>) = JSONObject()
        .put("shape", JSONArray(part.map { JSONObject().put("lat", it.lat).put("lon", it.lon) }))
        .put("costing", "bicycle")
        .put("shape_match", "map_snap")
        .put("units", "kilometers")
        .put("filters", JSONObject().put("action", "include").put("attributes", JSONArray(TRACE_ATTRIBUTES)))
        .toString()

    // A break in the match is a jump between two edges, so each edge gets its own line.
    private fun parsePieces(response: JSONObject): List<MatchedPiece> {
        val shape = decodePolyline(response.getString("shape"))
        val edges = response.getJSONArray("edges")
        return (0 until edges.length()).map { i ->
            val edge = edges.getJSONObject(i)
            MatchedPiece(
                wayId = edge.getLong("way_id"),
                name = edge.optJSONArray("names")?.optString(0),
                use = edge.getString("use"),
                meters = edge.getDouble("length") * 1000,
                points = shape.subList(edge.getInt("begin_shape_index"), edge.getInt("end_shape_index") + 1),
            )
        }
    }

    /** The response has one matched point for each point of [part]. */
    private fun missingMeters(part: List<GeoPoint>, response: JSONObject): Double {
        val matched = response.getJSONArray("matched_points")
        return (1 until part.size).sumOf { i ->
            val point = matched.getJSONObject(i)
            val found = point.getString("type") != "unmatched" && point.getDouble("distance_from_trace_point") <= MAX_METERS_TO_STREET
            if (found) 0.0 else part[i - 1].metersTo(part[i])
        }
    }

    private fun request(from: GeoPoint, to: GeoPoint, mode: TravelMode, style: BikeStyle) = JSONObject()
        .put("locations", JSONArray(listOf(from, to).map { it.toLocation() }))
        .put("costing", when (mode) {
            TravelMode.WALK -> "pedestrian"
            TravelMode.BIKE -> "bicycle"
            TravelMode.CAR -> "auto"
        })
        .put("costing_options", JSONObject().put("bicycle", JSONObject().put("use_roads", when (style) {
            BikeStyle.QUIET -> 0.0
            BikeStyle.FAST -> 1.0
        })))
        .put("alternates", ALTERNATIVES)
        .put("units", "kilometers")
        .put("directions_type", "none") // no turn-by-turn texts
        .toString()

    private fun GeoPoint.toLocation() = JSONObject()
        .put("lat", lat).put("lon", lon).put("search_cutoff", MAX_METERS_TO_ROAD)

    private fun parse(response: String): List<Route> {
        val json = JSONObject(response)
        val others = json.optJSONArray("alternates") ?: JSONArray() // left out when there are none
        return listOf(json.toRoute()) + (0 until others.length()).map { others.getJSONObject(it).toRoute() }
    }

    private fun JSONObject.toRoute(): Route {
        val trip = getJSONObject("trip")
        val summary = trip.getJSONObject("summary")
        val legs = trip.getJSONArray("legs")
        return Route(
            points = (0 until legs.length()).flatMap { decodePolyline(legs.getJSONObject(it).getString("shape")) },
            meters = summary.getDouble("length") * 1000,
            seconds = summary.getDouble("time"),
        )
    }

    private inline fun <T> timed(what: String, block: () -> T): T {
        val start = SystemClock.elapsedRealtimeNanos()
        return block().also { Log.i(TAG, "$what in ${(SystemClock.elapsedRealtimeNanos() - start) / 1_000_000} ms") }
    }

    private companion object {
        const val TAG = "Router"

        /** Valhalla's default is 35 km, which would silently route to the edge of the region. */
        const val MAX_METERS_TO_ROAD = 1000

        /** As many as the library's default config allows. There may be fewer. */
        const val ALTERNATIVES = 2

        /** Valhalla's own limit is 16,000 points and 200 km per request. */
        const val MAX_TRACE_POINTS = 10_000

        /** A reading further than this from its street counts as not matched. */
        const val MAX_METERS_TO_STREET = 25.0

        val TRACE_ATTRIBUTES = listOf(
            "shape", "edge.way_id", "edge.names", "edge.use", "edge.length", "edge.begin_shape_index",
            "edge.end_shape_index", "matched.type", "matched.distance_from_trace_point",
        )

        /** Too far apart, not connected, no road nearby, no path. See Valhalla's `exceptions.cc`. */
        val NO_ROUTE_CODES = setOf(154, 170, 171, 442)
    }
}
