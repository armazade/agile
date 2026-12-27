package dev.offlinemaps

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.location.Location
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** Draws `<region>.pmtiles` with the style in `style/`, both from [dataDir]. */
class MapLibreSource(context: Context, private val region: Region, private val dataDir: File) : MapSource {
    override val attribution = "© OpenStreetMap contributors · © OpenMapTiles (CC BY 4.0)"

    private val styleFile = File(dataDir, "style/style.json")

    init {
        MapLibre.getInstance(context)
        // We hold no network permissions; this stops MapLibre from querying connectivity.
        MapLibre.setConnected(false)
    }

    @Composable
    override fun Map(
        position: Position?,
        following: Boolean,
        onFollowingLost: () -> Unit,
        onError: (String) -> Unit,
        padding: PaddingValues,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val currentOnFollowingLost by rememberUpdatedState(onFollowingLost)
        val currentOnError by rememberUpdatedState(onError)
        // Latitude, longitude and zoom, kept when Android recreates the app.
        var camera by rememberSaveable { mutableStateOf(doubleArrayOf(region.center.lat, region.center.lon, 13.0)) }
        // Set once the style is loaded, because the dot is drawn as part of the style.
        var ready by remember { mutableStateOf<MapLibreMap?>(null) }

        val missing = remember { listOf(region.map(dataDir), styleFile).filterNot(File::canRead) }
        LaunchedEffect(missing) {
            if (missing.isNotEmpty()) currentOnError("Map data is missing: ${missing.joinToString { it.name }}")
        }

        val view = remember {
            MapView(
                context,
                MapLibreMapOptions.createFromAttributes(context)
                    .camera(CameraPosition.Builder().target(LatLng(camera[0], camera[1])).zoom(camera[2]).build())
                    .foregroundLoadColor(LAND_COLOR),
            ).apply {
                logRendering(this)
                addOnDidFailLoadingMapListener { currentOnError("The map could not be loaded: $it") }
                if (missing.isNotEmpty()) return@apply
                getMapAsync { map ->
                    map.setMinZoomPreference(MIN_ZOOM)
                    map.setMaxZoomPreference(MAX_ZOOM)
                    map.setLatLngBoundsForCameraTarget(region.bounds())
                    map.uiSettings.isLogoEnabled = false
                    map.uiSettings.isAttributionEnabled = false // the screen shows [attribution]
                    map.addOnCameraIdleListener {
                        map.cameraPosition.let { c -> c.target?.let { camera = doubleArrayOf(it.latitude, it.longitude, c.zoom) } }
                    }
                    map.setStyle(Style.Builder().fromJson(loadStyle())) { style ->
                        prepareDot(context, map, style) { currentOnFollowingLost() }
                        ready = map
                    }
                }
            }
        }

        MapViewLifecycle(view)
        val density = LocalDensity.current
        AndroidView(factory = { view }, modifier = modifier) {
            val top = with(density) { (padding.calculateTopPadding() + 12.dp).roundToPx() }
            val side = with(density) { 12.dp.roundToPx() }
            view.getMapAsync { map ->
                map.uiSettings.compassGravity = Gravity.TOP or Gravity.END
                map.uiSettings.setCompassMargins(side, top, side, side)
            }
        }

        LaunchedEffect(ready, position) { ready?.showDot(position) }
        LaunchedEffect(ready, position != null, following) { ready?.follow(following && position != null) }
    }

    private fun loadStyle() = styleFile.readText()
        .replace("{DATA_DIR}", dataDir.path)
        .replace("{REGION}", region.name)

    private fun prepareDot(context: Context, map: MapLibreMap, style: Style, onFollowingLost: () -> Unit) {
        map.locationComponent.apply {
            // Positions come from GpsPositions, never from an engine inside MapLibre.
            activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style).useDefaultLocationEngine(false).build(),
            )
            renderMode = RenderMode.NORMAL
            addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                override fun onCameraTrackingDismissed() = onFollowingLost()
                override fun onCameraTrackingChanged(currentMode: Int) = Unit
            })
        }
        // Before the first fix nothing is tracked yet, so MapLibre reports no lost tracking.
        map.addOnCameraMoveStartedListener { reason ->
            if (reason == REASON_API_GESTURE && map.locationComponent.cameraMode == CameraMode.NONE) onFollowingLost()
        }
    }

    // MapLibre asks for the permission here because its own engine needs it; we use none.
    @SuppressLint("MissingPermission")
    private fun MapLibreMap.showDot(position: Position?) {
        locationComponent.isLocationComponentEnabled = position != null
        if (position == null) return
        locationComponent.forceLocationUpdate(Location("gps").apply {
            latitude = position.point.lat
            longitude = position.point.lon
            accuracy = position.accuracy
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
    }

    private fun MapLibreMap.follow(on: Boolean) {
        val mode = if (on) CameraMode.TRACKING else CameraMode.NONE
        if (locationComponent.cameraMode == mode) return
        val zoom = if (on) maxOf(cameraPosition.zoom, FOLLOW_ZOOM) else null
        locationComponent.setCameraMode(mode, 750L, zoom, null, null, null)
    }

    private fun logRendering(view: MapView) {
        var done = false
        view.addOnDidFinishRenderingMapListener { fully ->
            if (fully && !done) {
                done = true
                Log.i(TAG, "fully rendered ${SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()} ms after process start")
            }
        }
        view.addOnStyleImageMissingListener { Log.w(TAG, "missing icon: $it") }
    }

    private fun Region.bounds() = LatLngBounds.from(northEast.lat, northEast.lon, southWest.lat, southWest.lon)

    private companion object {
        const val TAG = "Map"
        const val MIN_ZOOM = 8.0
        const val MAX_ZOOM = 20.0
        const val FOLLOW_ZOOM = 15.0
        val LAND_COLOR = Color.rgb(0xf8, 0xf4, 0xf0) // the style's background
    }
}

/** Forwards the activity's lifecycle to [view], which MapLibre requires. */
@Composable
private fun MapViewLifecycle(view: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        // A new observer is first replayed up to the current state, so none of these is missed.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> view.onCreate(null)
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
}
