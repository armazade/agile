package dev.offlinemaps

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import kotlin.concurrent.thread
import maps.core.hello
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** M0 risk spike, throwaway: runs the three on-device checks and logs them under "M0". */
class MainActivity : Activity() {
    private lateinit var mapView: MapView
    private lateinit var status: TextView
    private val region = Region.current

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val started = SystemClock.elapsedRealtime()
        MapLibre.getInstance(this)
        // We hold no network permissions; this stops MapLibre from querying connectivity.
        MapLibre.setConnected(false)

        mapView = MapView(this)
        status = TextView(this).apply {
            setBackgroundColor(Color.argb(210, 255, 255, 255)); setTextColor(Color.BLACK); setPadding(24, 24, 24, 24)
        }
        setContentView(FrameLayout(this).apply {
            addView(mapView)
            addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        })
        mapView.onCreate(savedInstanceState)

        val airplane = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        report("airplane mode: $airplane")
        report(runCatching { "rust: " + hello("Köpenick") }.getOrElse { "rust FAILED: $it" })
        startMap(started)
        thread { runCatching { route() }.onFailure { Log.e(TAG, "route", it); report("route FAILED: $it") } }
    }

    private fun startMap(started: Long) {
        val file = region.map(getExternalFilesDir(null)!!)
        if (!file.canRead()) return report("map FAILED: cannot read $file")
        var done = false
        mapView.addOnDidFailLoadingMapListener { report("map FAILED: $it") }
        mapView.addOnDidFinishRenderingMapListener { fully ->
            if (fully && !done) { done = true; report("map: fully rendered ${SystemClock.elapsedRealtime() - started} ms after onCreate") }
        }
        val style = assets.open("style.json").bufferedReader().readText().replace("{PMTILES_PATH}", file.path)
        mapView.getMapAsync { map ->
            map.cameraPosition = CameraPosition.Builder()
                .target(LatLng(region.centerLat, region.centerLon)).zoom(13.0).build()
            map.addOnCameraIdleListener { Log.i(TAG, "camera idle: ${map.cameraPosition.target} zoom ${map.cameraPosition.zoom}") }
            map.addOnCameraMoveStartedListener { Log.i(TAG, "camera move started, reason $it (1 = finger)") }
            map.setStyle(Style.Builder().fromJson(style))
        }
    }

    private fun route() {
        val file = region.routing(getExternalFilesDir(null)!!)
        check(file.canRead()) { "cannot read $file" }
        val t0 = System.nanoTime()
        Valhalla(applicationContext, ValhallaConfigFactory.usingTileExtract(file.path)).use { engine ->
            report("route: engine ready in ${ms(t0)} ms")
            for (mode in listOf("pedestrian", "bicycle", "auto")) {
                val (a, b) = region.sampleFrom to region.sampleTo
                val request = """{"locations":[{"lat":${a.first},"lon":${a.second}},{"lat":${b.first},"lon":${b.second}}],"costing":"$mode"}"""
                val times = ArrayList<Double>()
                var body = ""
                repeat(20) { val t = System.nanoTime(); body = engine.routeRaw(request); times += ms(t) }
                val trip = JSONObject(body).getJSONObject("trip")
                val s = trip.getJSONObject("summary")
                val sorted = times.sorted()
                report("route $mode: ${s.getDouble("length")} km, ${(s.getDouble("time") / 60).toInt()} min; " +
                    "first ${times[0]} ms, median ${sorted[10]} ms, max ${sorted.last()} ms")
            }
        }
    }

    private fun ms(since: Long) = Math.round((System.nanoTime() - since) / 1e5) / 10.0

    private fun report(line: String) {
        Log.i(TAG, line)
        runOnUiThread { status.append("$line\n") }
    }

    override fun onStart() { super.onStart(); mapView.onStart() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() { mapView.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { mapView.onDestroy(); super.onDestroy() }

    private companion object { const val TAG = "M0" }
}
