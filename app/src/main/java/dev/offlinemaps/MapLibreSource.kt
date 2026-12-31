package dev.offlinemaps

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.location.Location
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.flow.Flow
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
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
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM
import org.maplibre.android.style.layers.Property.LINE_CAP_ROUND
import org.maplibre.android.style.layers.Property.LINE_JOIN_ROUND
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point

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
        pin: GeoPoint?,
        route: Route?,
        lines: List<MapLine>,
        moves: Flow<GeoPoint>,
        onCenter: (GeoPoint) -> Unit,
        onFollowingLost: () -> Unit,
        onLongPress: (GeoPoint) -> Unit,
        onError: (String) -> Unit,
        padding: PaddingValues,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val currentOnCenter by rememberUpdatedState(onCenter)
        val currentOnFollowingLost by rememberUpdatedState(onFollowingLost)
        val currentOnLongPress by rememberUpdatedState(onLongPress)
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
                    currentOnCenter(GeoPoint(camera[0], camera[1]))
                    map.addOnCameraIdleListener {
                        val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                        camera = doubleArrayOf(target.latitude, target.longitude, map.cameraPosition.zoom)
                        currentOnCenter(GeoPoint(target.latitude, target.longitude))
                    }
                    map.addOnMapLongClickListener { point ->
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        currentOnLongPress(GeoPoint(point.latitude, point.longitude))
                        true
                    }
                    map.setStyle(Style.Builder().fromJson(loadStyle())) { style ->
                        prepareRoute(context, style) // before the dot, so the dot is drawn on top
                        prepareDot(context, map, style) { currentOnFollowingLost() }
                        ready = map
                    }
                }
            }
        }

        MapViewLifecycle(view)
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        AndroidView(factory = { view }, modifier = modifier) {
            val top = with(density) { (padding.calculateTopPadding() + 12.dp).roundToPx() }
            val side = with(density) { 12.dp.roundToPx() }
            view.getMapAsync { map ->
                map.uiSettings.compassGravity = Gravity.TOP or Gravity.END
                map.uiSettings.setCompassMargins(side, top, side, side)
            }
        }

        fun fitPadding() = with(density) {
            intArrayOf(
                padding.calculateLeftPadding(direction).roundToPx() + FIT_MARGIN.roundToPx(),
                padding.calculateTopPadding().roundToPx() + FIT_MARGIN.roundToPx(),
                padding.calculateRightPadding(direction).roundToPx() + FIT_MARGIN.roundToPx(),
                padding.calculateBottomPadding().roundToPx() + FIT_MARGIN.roundToPx(),
            )
        }

        LaunchedEffect(ready, position) { ready?.showDot(position) }
        LaunchedEffect(ready, position != null, following) { ready?.follow(following && position != null) }
        LaunchedEffect(ready, pin) { ready?.show(PIN, pin?.let { Point.fromLngLat(it.lon, it.lat) }) }
        LaunchedEffect(ready, moves) {
            val map = ready ?: return@LaunchedEffect
            moves.collect { map.moveTo(it) }
        }
        LaunchedEffect(ready, route) {
            val line = route?.points?.toLineString()
            ready?.show(ROUTE, line)
            if (line != null) ready?.fit(line, fitPadding())
        }
        LaunchedEffect(ready, lines) { ready?.showLines(lines) }
        LaunchedEffect(ready, lines.firstOrNull()?.parts) {
            val all = lines.firstOrNull()?.parts?.flatten().orEmpty()
            if (all.size > 1) ready?.fit(all.toLineString(), fitPadding())
        }
    }

    private fun loadStyle() = styleFile.readText()
        .replace("{DATA_DIR}", dataDir.path)
        .replace("{REGION}", region.name)

    private fun prepareRoute(context: Context, style: Style) {
        style.addSource(GeoJsonSource(ROUTE))
        style.addSource(GeoJsonSource(PIN))
        val firstLabel = style.layers.first { it is SymbolLayer }.id
        for ((id, color, width) in listOf(Triple("route-casing", ROUTE_CASING_COLOR, 9f), Triple("route-line", ROUTE_COLOR, 6f))) {
            val line = LineLayer(id, ROUTE).withProperties(
                lineColor(color), lineWidth(width), lineCap(LINE_CAP_ROUND), lineJoin(LINE_JOIN_ROUND),
            )
            style.addLayerBelow(line, firstLabel)
        }
        style.addImage(PIN, checkNotNull(context.getDrawable(R.drawable.ic_destination)))
        style.addLayer(
            SymbolLayer(PIN, PIN).withProperties(
                iconImage(PIN), iconAnchor(ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true),
            ),
        )
    }

    /** Puts [shape] into one of the sources made by [prepareRoute], or empties it. */
    private fun MapLibreMap.show(source: String, shape: Geometry?) {
        val features = listOfNotNull(shape?.let { Feature.fromGeometry(it) })
        style?.getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    /** The source and layer are made on first use, so a map without lines does not pay for them. */
    private fun MapLibreMap.showLines(lines: List<MapLine>) {
        val style = style ?: return
        var source = style.getSourceAs<GeoJsonSource>(LINES)
        if (source == null) {
            if (lines.isEmpty()) return
            source = GeoJsonSource(LINES).also(style::addSource)
            val layer = LineLayer(LINES, LINES).withProperties(
                lineColor(Expression.toColor(Expression.get("color"))), lineWidth(Expression.get("width")),
                lineCap(LINE_CAP_ROUND), lineJoin(LINE_JOIN_ROUND),
            )
            style.addLayerBelow(layer, style.layers.first { it is SymbolLayer }.id)
        }
        source.setGeoJson(FeatureCollection.fromFeatures(lines.map { line ->
            Feature.fromGeometry(MultiLineString.fromLineStrings(line.parts.map { it.toLineString() })).apply {
                addStringProperty("color", "#%06x".format(line.color and 0xffffff))
                addNumberProperty("width", line.width)
            }
        }))
    }

    private fun List<GeoPoint>.toLineString() = LineString.fromLngLats(map { Point.fromLngLat(it.lon, it.lat) })

    private fun MapLibreMap.moveTo(point: GeoPoint) {
        follow(false) // or the next position would pull the camera back
        val zoom = maxOf(cameraPosition.zoom, PLACE_ZOOM)
        animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), zoom), 750)
    }

    /** [padding] is left, top, right, bottom in pixels. */
    private fun MapLibreMap.fit(line: LineString, padding: IntArray) {
        val camera = getCameraForGeometry(line, padding) ?: return
        val zoom = minOf(camera.zoom, MAX_FIT_ZOOM) // a very short route would zoom in all the way
        animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(camera).zoom(zoom).build()), 750)
    }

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
        const val PLACE_ZOOM = 16.0
        const val MAX_FIT_ZOOM = 17.0
        val FIT_MARGIN = 48.dp // room for the pin
        const val ROUTE = "route" // ids of our own sources, layers and images
        const val PIN = "pin"
        const val LINES = "lines"
        val ROUTE_COLOR = Color.rgb(0x25, 0x63, 0xeb)
        val ROUTE_CASING_COLOR = Color.rgb(0x1e, 0x3a, 0x8a)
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
