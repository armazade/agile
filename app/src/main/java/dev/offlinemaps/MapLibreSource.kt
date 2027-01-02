package dev.offlinemaps

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.RectF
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
import androidx.compose.runtime.withFrameNanos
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
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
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
import org.maplibre.android.style.expressions.Expression.exponential
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM
import org.maplibre.android.style.layers.Property.LINE_CAP_ROUND
import org.maplibre.android.style.layers.Property.LINE_JOIN_ROUND
import org.maplibre.android.style.layers.Property.NONE
import org.maplibre.android.style.layers.Property.TEXT_ANCHOR_TOP
import org.maplibre.android.style.layers.Property.VISIBLE
import org.maplibre.android.style.layers.PropertyFactory.backgroundColor
import org.maplibre.android.style.layers.PropertyFactory.backgroundOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineSortKey
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textMaxWidth
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textOptional
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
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
        routes: List<Route>,
        chosen: Int,
        lines: List<MapLine>,
        lit: List<List<GeoPoint>>?,
        places: PlacesOnMap?,
        saved: List<SavedPlace>,
        moves: Flow<GeoPoint>,
        onCenter: (GeoPoint) -> Unit,
        onFollowingLost: () -> Unit,
        onLongPress: (GeoPoint) -> Unit,
        onPlace: (Place) -> Unit,
        onRoute: (Int) -> Unit,
        onError: (String) -> Unit,
        onRendered: () -> Unit,
        padding: PaddingValues,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val currentOnCenter by rememberUpdatedState(onCenter)
        val currentOnFollowingLost by rememberUpdatedState(onFollowingLost)
        val currentOnLongPress by rememberUpdatedState(onLongPress)
        val currentOnPlace by rememberUpdatedState(onPlace)
        val currentOnRoute by rememberUpdatedState(onRoute)
        val currentRoutes by rememberUpdatedState(routes)
        val currentChosen by rememberUpdatedState(chosen)
        val currentPadding by rememberUpdatedState(padding)
        val currentPlaces by rememberUpdatedState(places)
        val currentSaved by rememberUpdatedState(saved)
        val currentOnError by rememberUpdatedState(onError)
        val currentOnRendered by rememberUpdatedState(onRendered)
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
                    .foregroundLoadColor(if (lit == null) LAND_COLOR else DIM_LAND_COLOR),
            ).apply {
                onceRendered(this) { currentOnRendered() }
                addOnStyleImageMissingListener { id -> addMissingImage(context, this, id) }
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
                    map.addOnMapClickListener { point ->
                        val other = if (currentRoutes.size > 1) map.otherRouteAt(point, this, currentChosen) else null
                        if (other != null) currentOnRoute(other)
                        other != null || map.tap(point, this, currentPlaces, currentSaved, { currentOnFollowingLost() }) { currentOnPlace(it) }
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
                currentPadding.calculateLeftPadding(direction).roundToPx() + FIT_MARGIN.roundToPx(),
                currentPadding.calculateTopPadding().roundToPx() + FIT_MARGIN.roundToPx(),
                currentPadding.calculateRightPadding(direction).roundToPx() + FIT_MARGIN.roundToPx(),
                currentPadding.calculateBottomPadding().roundToPx() + FIT_MARGIN.roundToPx(),
            )
        }

        LaunchedEffect(ready, position) { ready?.showDot(position) }
        LaunchedEffect(ready, position != null, following) { ready?.follow(following && position != null) }
        LaunchedEffect(ready, pin) { ready?.show(PIN, pin?.let { Point.fromLngLat(it.lon, it.lat) }) }
        LaunchedEffect(ready, moves) {
            val map = ready ?: return@LaunchedEffect
            moves.collect { map.moveTo(it) }
        }
        LaunchedEffect(ready, routes, chosen) { ready?.showRoutes(routes, chosen) }
        LaunchedEffect(ready, routes) {
            val map = ready ?: return@LaunchedEffect
            if (routes.isEmpty()) return@LaunchedEffect
            // The panel grows with the routes it lists, and its new height arrives in [padding] one frame later.
            repeat(2) { withFrameNanos {} }
            map.fit(routes.flatMap { it.points }.toLineString(), fitPadding())
        }
        LaunchedEffect(ready, lit) { ready?.showLit(lit) }
        var moved by remember { mutableStateOf<PlacesOnMap?>(null) }
        LaunchedEffect(ready, places) {
            val map = ready ?: return@LaunchedEffect
            map.showPlaces(context, places)
            if (places == null || places === moved) return@LaunchedEffect // shown again after a route
            moved = places
            map.moveTo(places, fitPadding())
        }
        LaunchedEffect(ready, saved) { ready?.showSaved(context, saved) }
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
        val isChosen = Expression.get(CHOSEN)
        fun colors(chosen: Int, other: Int) = lineColor(Expression.switchCase(isChosen, Expression.color(chosen), Expression.color(other)))
        for ((id, color, width) in listOf(
            Triple(ROUTE_CASING, colors(ROUTE_CASING_COLOR, OTHER_ROUTE_CASING_COLOR), 9f),
            Triple(ROUTE_LINE, colors(ROUTE_COLOR, OTHER_ROUTE_COLOR), 6f),
        )) {
            val line = LineLayer(id, ROUTE).withProperties(
                color, lineWidth(width), lineCap(LINE_CAP_ROUND), lineJoin(LINE_JOIN_ROUND),
                // The chosen one lies over the others where they share a street.
                lineSortKey(Expression.switchCase(isChosen, Expression.literal(1f), Expression.literal(0f))),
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

    /** Puts [shape] into one of our sources, or empties it. */
    private fun MapLibreMap.show(source: String, shape: Geometry?) {
        val features = listOfNotNull(shape?.let { Feature.fromGeometry(it) })
        style?.getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun MapLibreMap.showRoutes(routes: List<Route>, chosen: Int) {
        style?.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(routes.mapIndexed { i, route ->
            Feature.fromGeometry(route.points.toLineString()).apply {
                addBooleanProperty(CHOSEN, i == chosen)
                addNumberProperty(INDEX, i)
            }
        }))
    }

    /** The index of a route at [point] that is not the [chosen] one; null where that one runs too. */
    private fun MapLibreMap.otherRouteAt(point: LatLng, view: MapView, chosen: Int): Int? =
        queryRenderedFeatures(around(point, view), ROUTE_LINE).map { it.getNumberProperty(INDEX).toInt() }
            .takeIf { chosen !in it }?.minOrNull()

    /** What counts as tapped by a finger at [point], on the screen. */
    private fun MapLibreMap.around(point: LatLng, view: MapView): RectF {
        val at = projection.toScreenLocation(point)
        val reach = TAP_REACH * view.resources.displayMetrics.density
        return RectF(at.x - reach, at.y - reach, at.x + reach, at.y + reach)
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

    /**
     * Dims the map and draws [lit] on top, or undoes both if it is null. Each layer is made on first
     * use, as in [showLines]: at the start there is nothing to light up yet, and the map must not wait.
     */
    private suspend fun MapLibreMap.showLit(lit: List<List<GeoPoint>>?) {
        val style = style ?: return
        if (lit != null && style.getLayer(DIM) == null) {
            // Over the whole map except its labels, and below the route.
            style.addLayerBelow(BackgroundLayer(DIM).withProperties(backgroundColor(DIM_COLOR), backgroundOpacity(DIM_OPACITY)), ROUTE_CASING)
        }
        if (!lit.isNullOrEmpty() && style.getLayer(LIT) == null) {
            style.addSource(GeoJsonSource(LIT))
            val width = interpolate(exponential(1.5f), zoom(), stop(9, 1.5f), stop(13, 3.5f), stop(16, 9f), stop(19, 28f))
            val line = LineLayer(LIT, LIT).withProperties(
                lineColor(LIT_COLOR), lineWidth(width), lineCap(LINE_CAP_ROUND), lineJoin(LINE_JOIN_ROUND),
            )
            style.addLayerBelow(line, ROUTE_CASING)
        }
        for (id in listOf(DIM, LIT)) style.getLayer(id)?.setProperties(visibility(if (lit == null) NONE else VISIBLE))
        if (lit == null || style.getLayer(LIT) == null) return
        show(LIT, withContext(Dispatchers.Default) { MultiLineString.fromLineStrings(lit.map { it.toLineString() }) })
    }

    /** Makes the small icons of the categories when the map first needs one, so the start does not pay for them. */
    private fun addMissingImage(context: Context, view: MapView, id: String) {
        val category = Category.entries.find { id == SMALL_ICON + it.name.lowercase() }
        if (category == null) Log.w(TAG, "missing icon: $id")
        else view.getMapAsync { it.style?.addImage(id, category.marker(context, SMALL_MARKER)) }
    }

    /** Marks [shown] and hides the places that are part of the map, or the reverse if it is null. */
    private suspend fun MapLibreMap.showPlaces(context: Context, shown: PlacesOnMap?) {
        val style = style ?: return
        if (shown == null && style.getSource(PLACES) == null) return
        for (layer in style.layers) if (layer.id.startsWith(MAP_PLACES)) layer.setProperties(visibility(if (shown == null) VISIBLE else NONE))
        if (style.getSource(PLACES) == null) preparePlaces(style)
        val source = style.getSourceAs<GeoJsonSource>(PLACES) ?: return
        if (shown == null) {
            source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val features = withContext(Dispatchers.Default) {
            FeatureCollection.fromFeatures(shown.places.mapIndexed { i, place ->
                Feature.fromGeometry(Point.fromLngLat(place.point.lon, place.point.lat)).apply {
                    addStringProperty("name", place.name)
                    addNumberProperty(INDEX, i)
                }
            })
        }
        val icon = BIG_ICON + shown.category.name.lowercase()
        if (style.getImage(icon) == null) style.addImage(icon, shown.category.marker(context, BIG_MARKER))
        style.getLayer(PLACES)?.setProperties(iconImage(icon))
        style.getLayer(GROUPS)?.setProperties(circleColor(shown.category.look.color))
        source.setGeoJson(features)
    }

    private fun preparePlaces(style: Style) {
        val grouping = GeoJsonOptions().withCluster(true).withClusterRadius(GROUP_RADIUS).withClusterMaxZoom(GROUP_MAX_ZOOM)
        style.addSource(GeoJsonSource(PLACES, grouping))
        val above = if (style.getLayer(SAVED) != null) SAVED else PIN // saved places are never covered
        val isGroup = Expression.has(COUNT)
        val count = Expression.get(COUNT)
        style.addLayerBelow(
            SymbolLayer(PLACES, PLACES).withFilter(Expression.not(isGroup)).withProperties(
                iconAllowOverlap(true), textField(Expression.get("name")), textFont(arrayOf("Noto Sans Regular")), textSize(12f),
                textAnchor(TEXT_ANCHOR_TOP), textOffset(arrayOf(0f, 1.2f)), textMaxWidth(9f), textOptional(true),
                textColor(LABEL_COLOR), textHaloColor(Color.WHITE), textHaloWidth(1.5f),
            ),
            above,
        )
        style.addLayerBelow(
            CircleLayer(GROUPS, PLACES).withFilter(isGroup).withProperties(
                circleRadius(Expression.step(count, Expression.literal(16f), stop(50, 20f), stop(500, 25f))),
                circleStrokeColor(Color.WHITE), circleStrokeWidth(2f),
            ),
            above,
        )
        style.addLayerBelow(
            SymbolLayer(GROUP_COUNTS, PLACES).withFilter(isGroup).withProperties(
                textField(Expression.toString(count)), textFont(arrayOf("Noto Sans Bold")), textSize(13f),
                textColor(Color.WHITE), textAllowOverlap(true), textIgnorePlacement(true),
            ),
            above,
        )
    }

    /** The source and layer are made on first use, as in [showLines]. */
    private fun MapLibreMap.showSaved(context: Context, saved: List<SavedPlace>) {
        val style = style ?: return
        if (style.getSource(SAVED) == null) {
            if (saved.isEmpty()) return
            style.addSource(GeoJsonSource(SAVED))
            for (group in listOf(Group.Home, Group.Work, Group.FAVOURITES)) {
                style.addImage(group.markerId, group.marker(context, SAVED_MARKER))
            }
            val layer = SymbolLayer(SAVED, SAVED).withProperties(
                iconImage(Expression.get("icon")), iconAllowOverlap(true), textField(Expression.get("name")),
                textFont(arrayOf("Noto Sans Bold")), textSize(12f), textAnchor(TEXT_ANCHOR_TOP), textOffset(arrayOf(0f, 1.2f)),
                textMaxWidth(9f), textOptional(true), textColor(LABEL_COLOR), textHaloColor(Color.WHITE), textHaloWidth(1.5f),
            )
            style.addLayerBelow(layer, PIN)
        }
        style.getSourceAs<GeoJsonSource>(SAVED)?.setGeoJson(FeatureCollection.fromFeatures(saved.map {
            Feature.fromGeometry(Point.fromLngLat(it.place.point.lon, it.place.point.lat)).apply {
                addStringProperty("name", it.name)
                addStringProperty("icon", it.group.markerId)
                addStringProperty(SAVED_ID, it.id)
            }
        }))
    }

    /** All lists look the same. */
    private val Group.markerId get() = when (this) {
        Group.Home -> "saved-home"
        Group.Work -> "saved-work"
        is Group.Named -> "saved-list"
    }

    private fun MapLibreMap.moveTo(shown: PlacesOnMap, padding: IntArray) {
        val points = shown.places.map { it.point }
        val visible = projection.visibleRegion.latLngBounds
        val center = cameraPosition.target ?: return
        when {
            points.isEmpty() -> Unit
            shown.fit && points.size > 1 -> fit(points.toLineString(), padding)
            shown.fit -> moveTo(points.single())
            points.none { visible.contains(LatLng(it.lat, it.lon)) } ->
                fit(listOf(GeoPoint(center.latitude, center.longitude), points.first()).toLineString(), padding)
        }
    }

    /** Calls [onPlace] with the place at [point], or zooms in on a group. Returns whether there was either. */
    private fun MapLibreMap.tap(
        point: LatLng, view: MapView, shown: PlacesOnMap?, saved: List<SavedPlace>, onFollowingLost: () -> Unit, onPlace: (Place) -> Unit,
    ): Boolean {
        val style = style ?: return false
        val at = projection.toScreenLocation(point)
        val layers = style.layers.filter { it.id == PLACES || it.id == GROUPS || it.id == SAVED || it is SymbolLayer && it.sourceLayer == "poi" }
        // A label can be far from its place, so this does not ask how far that is, only which is closest.
        val feature = queryRenderedFeatures(around(point, view), *layers.map { it.id }.toTypedArray())
            .filter { it.geometry() is Point }
            .minByOrNull {
                val screen = projection.toScreenLocation((it.geometry() as Point).toLatLng())
                hypot(screen.x - at.x, screen.y - at.y)
            } ?: return false
        val target = feature.geometry() as Point
        when {
            feature.hasProperty(COUNT) -> {
                val zoom = style.getSourceAs<GeoJsonSource>(PLACES)?.getClusterExpansionZoom(feature) ?: return false
                follow(false) // or the next position would pull the camera back
                onFollowingLost()
                animateCamera(CameraUpdateFactory.newLatLngZoom(target.toLatLng(), zoom.toDouble()), 500)
            }
            feature.hasProperty(SAVED_ID) ->
                onPlace(saved.find { it.id == feature.getStringProperty(SAVED_ID) }?.shown ?: return false)
            feature.hasProperty(INDEX) -> onPlace(shown?.places?.getOrNull(feature.getNumberProperty(INDEX).toInt()) ?: return false)
            else -> onPlace(feature.toPlace(target))
        }
        return true
    }

    /** A place from the map tiles. */
    private fun Feature.toPlace(at: Point): Place {
        fun text(key: String) = if (hasNonNullValueForProperty(key)) getStringProperty(key) else ""
        // Here the subclass is the religion or the sport.
        val general = text("class").takeIf { it == "place_of_worship" || it == "pitch" }
        return Place(text("name"), general ?: text("subclass").ifEmpty { text("class") }, "", "", GeoPoint(at.latitude(), at.longitude()))
    }

    private fun Point.toLatLng() = LatLng(latitude(), longitude())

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

    private fun onceRendered(view: MapView, onRendered: () -> Unit) {
        var done = false
        view.addOnDidFinishRenderingMapListener { fully ->
            if (fully && !done) {
                done = true
                Log.i(TAG, "fully rendered ${SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()} ms after process start")
                onRendered()
            }
        }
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
        const val ROUTE_CASING = "route-casing"
        const val ROUTE_LINE = "route-line"
        const val DIM = "dim"
        const val LIT = "lit"
        const val PLACES = "places"
        const val GROUPS = "place-groups"
        const val GROUP_COUNTS = "place-group-counts"
        const val SAVED = "saved"
        const val MAP_PLACES = "poi-level" // the style's own layers; stations are not among them
        const val INDEX = "index" // property of our places and routes
        const val CHOSEN = "chosen" // property of our routes
        const val SAVED_ID = "saved-id" // property of saved places
        const val COUNT = "point_count" // property MapLibre gives to a group
        const val GROUP_RADIUS = 44 // dp
        const val GROUP_MAX_ZOOM = 15
        const val SMALL_ICON = "category-" // the names in the style, see build-style.py
        const val BIG_ICON = "big-category-"
        const val SMALL_MARKER = 17f // dp
        const val BIG_MARKER = 28f
        const val SAVED_MARKER = 26f
        const val TAP_REACH = 16f // dp
        val LABEL_COLOR = Color.rgb(0x1f, 0x29, 0x37)
        val ROUTE_COLOR = Color.rgb(0x25, 0x63, 0xeb)
        val ROUTE_CASING_COLOR = Color.rgb(0x1e, 0x3a, 0x8a)
        val OTHER_ROUTE_COLOR = Color.rgb(0xa9, 0xc1, 0xf7)
        val OTHER_ROUTE_CASING_COLOR = Color.rgb(0x5b, 0x7c, 0xc4)
        val LAND_COLOR = Color.rgb(0xf8, 0xf4, 0xf0) // the style's background
        val DIM_COLOR = Color.rgb(0x1e, 0x29, 0x3b)
        const val DIM_OPACITY = 0.4f
        val DIM_LAND_COLOR = Color.rgb(0xa1, 0xa3, 0xa8) // the same background, dimmed
        val LIT_COLOR = Color.rgb(0xff, 0xd1, 0x4a)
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
