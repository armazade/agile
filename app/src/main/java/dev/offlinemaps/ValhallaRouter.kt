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

/** Routes on `<region>.tar` in [dataDir]. Keep one per process: loading the engine is slow and it is never closed. */
class ValhallaRouter(private val context: Context, region: Region, dataDir: File) : Router {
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
    override suspend fun route(from: GeoPoint, to: GeoPoint, mode: TravelMode): RouteResult = withContext(Dispatchers.IO) {
        if (!tiles.canRead()) return@withContext RouteResult.Failed("${tiles.name} is missing")
        try {
            val engine = engine
            val route = timed("$mode route") { parse(engine.routeRaw(request(from, to, mode))) }
            Log.i(TAG, "${route.meters.toInt()} m, ${route.seconds.toInt()} s, ${route.points.size} points")
            RouteResult.Found(route)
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

    private fun request(from: GeoPoint, to: GeoPoint, mode: TravelMode) = JSONObject()
        .put("locations", JSONArray(listOf(from, to).map { it.toLocation() }))
        .put("costing", when (mode) {
            TravelMode.WALK -> "pedestrian"
            TravelMode.BIKE -> "bicycle"
            TravelMode.CAR -> "auto"
        })
        .put("units", "kilometers")
        .put("directions_type", "none") // no turn-by-turn texts
        .toString()

    private fun GeoPoint.toLocation() = JSONObject()
        .put("lat", lat).put("lon", lon).put("search_cutoff", MAX_METERS_TO_ROAD)

    private fun parse(response: String): Route {
        val trip = JSONObject(response).getJSONObject("trip")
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

        /** Too far apart, not connected, no road nearby, no path. See Valhalla's `exceptions.cc`. */
        val NO_ROUTE_CODES = setOf(154, 170, 171, 442)
    }
}

/** Decodes Valhalla's line format: Google's polyline encoding, but with six decimals instead of five. */
private fun decodePolyline(encoded: String): List<GeoPoint> {
    var index = 0
    fun next(): Int {
        var result = 0
        var shift = 0
        do {
            val chunk = encoded[index++].code - 63
            result = result or ((chunk and 0x1f) shl shift)
            shift += 5
        } while (chunk >= 0x20)
        return if (result and 1 != 0) (result shr 1).inv() else result shr 1
    }

    var lat = 0
    var lon = 0
    return buildList {
        while (index < encoded.length) {
            lat += next()
            lon += next()
            add(GeoPoint(lat / 1e6, lon / 1e6))
        }
    }
}
