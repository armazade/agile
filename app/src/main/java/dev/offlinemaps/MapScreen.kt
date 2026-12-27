package dev.offlinemaps

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.CONFLATED
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@Composable
fun MapScreen(map: MapSource, router: Router, search: PlaceSearch, gps: GpsPositions, region: Region) {
    val activity = LocalActivity.current!!
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var permitted by remember { mutableStateOf(gps.permitted()) }
    var state by remember { mutableStateOf(GpsState(enabled = true)) }
    var following by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var searching by rememberSaveable { mutableStateOf(false) }
    // The search result being shown. Stays while a route to it is shown.
    var place by rememberSaveable(stateSaver = PlaceSaver) { mutableStateOf(null) }
    var center by remember { mutableStateOf(region.center) }
    val moves = remember { Channel<GeoPoint>(CONFLATED) }

    var destination by rememberSaveable(stateSaver = GeoPointSaver) { mutableStateOf(null) }
    var mode by rememberSaveable { mutableStateOf(TravelMode.WALK) }
    var result by remember { mutableStateOf<RouteResult?>(null) }
    // Where the route to the current destination began. Lets the mode change while GPS is lost.
    var start by remember(destination) { mutableStateOf<GeoPoint?>(null) }
    var panelHeight by remember { mutableIntStateOf(0) }

    LaunchedEffect(permitted) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            permitted = gps.permitted() // may have changed in Android's settings
            if (permitted) gps.updates().collect { state = it }
        }
    }

    var offer by remember { mutableStateOf<Job?>(null) }

    // The offer to open the settings stays until it is no longer needed.
    LaunchedEffect(permitted, state.enabled) {
        if (permitted && state.enabled) offer?.cancel()
    }

    fun offerSettings(message: Int, button: Int, intent: Intent) {
        offer?.cancel() // or they would queue up
        offer = scope.launch {
            val result = snackbar.showSnackbar(activity.getString(message), activity.getString(button), withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) activity.startActivity(intent)
        }
    }

    fun follow() {
        if (gps.enabled()) following = true
        else offerSettings(R.string.location_off, R.string.turn_on, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    var followOnceAllowed by rememberSaveable { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(RequestMultiplePermissions()) { _ ->
        permitted = gps.permitted()
        // No rationale after a refusal means Android will not show its dialog again.
        val blocked = GpsPositions.PERMISSIONS.none(activity::shouldShowRequestPermissionRationale)
        if (permitted && followOnceAllowed) follow()
        else if (!permitted && blocked) offerSettings(
            R.string.permission_blocked, R.string.settings,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
        )
    }

    val position = state.position.takeIf { permitted && state.enabled }
    val outside = position != null && position.point !in region
    val locationProblem = when {
        !permitted -> stringResource(R.string.permission_blocked)
        !state.enabled -> stringResource(R.string.location_off)
        position == null -> stringResource(R.string.waiting_for_gps)
        outside -> stringResource(R.string.outside_region, region.displayName)
        else -> null
    }

    // The route starts where the phone is now and stays as it is while the phone moves.
    val here by rememberUpdatedState(position?.point.takeUnless { outside })
    LaunchedEffect(destination, mode) {
        result = null
        val to = destination ?: return@LaunchedEffect
        val from = here ?: start ?: snapshotFlow { here }.filterNotNull().first()
        start = from
        result = router.route(from, to, mode)
        if (result is RouteResult.Found) following = false // the map shows the whole route instead
    }

    fun routeTo(point: GeoPoint) {
        destination = point
        if (!permitted) {
            followOnceAllowed = false
            askPermission.launch(GpsPositions.PERMISSIONS)
        } else if (!gps.enabled()) {
            offerSettings(R.string.location_off, R.string.turn_on, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    fun show(found: Place) {
        searching = false
        destination = null
        following = false
        place = found
        moves.trySend(found.point)
    }

    BackHandler(enabled = searching || destination != null || place != null) {
        when {
            searching -> searching = false
            destination != null -> destination = null // back to the place, if there is one
            else -> place = null
        }
    }

    // Without the keyboard, which only covers the map while searching.
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val panelPadding = with(LocalDensity.current) { if (destination != null || place != null) panelHeight.toDp() else 0.dp }

    Box(Modifier.fillMaxSize()) {
        map.Map(
            position = position,
            following = following && !outside,
            pin = destination ?: place?.point,
            route = (result as? RouteResult.Found)?.route,
            moves = remember { moves.receiveAsFlow() },
            onCenter = { center = it },
            onFollowingLost = { following = false },
            onLongPress = {
                place = null
                routeTo(it)
            },
            onError = { error = it },
            padding = PaddingValues(
                start = bars.calculateStartPadding(direction),
                top = bars.calculateTopPadding() + 12.dp + SEARCH_BAR_HEIGHT,
                end = bars.calculateEndPadding(direction),
                bottom = bars.calculateBottomPadding() + panelPadding,
            ),
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().padding(bars)) {
            // While a route is waiting for the position, the panel says so.
            val waiting = destination != null && result == null
            val message = error ?: locationProblem.takeIf { following && permitted && state.enabled && !waiting }
            Column(Modifier.align(Alignment.TopCenter).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SearchBar(
                    place?.name,
                    onOpen = { searching = true },
                    onClear = {
                        place = null
                        destination = null
                    },
                    Modifier,
                )
                if (message != null) Message(message, Modifier.padding(top = 12.dp))
            }

            Column(Modifier.align(Alignment.BottomCenter)) {
                val active = following && position != null && !outside
                FloatingActionButton(
                    onClick = {
                        followOnceAllowed = true
                        if (permitted) follow() else askPermission.launch(GpsPositions.PERMISSIONS)
                    },
                    modifier = Modifier.align(Alignment.End).padding(16.dp),
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.show_my_location))
                }
                SnackbarHost(snackbar)
                Text(
                    map.attribution,
                    Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
                val panel = Modifier.fillMaxWidth().onSizeChanged { panelHeight = it.height }.padding(12.dp)
                val shown = place
                if (destination != null) {
                    val text = when (val r = result) {
                        is RouteResult.Found -> r.route.summary()
                        RouteResult.NotFound -> stringResource(R.string.no_route)
                        is RouteResult.Failed -> stringResource(R.string.routing_failed, r.reason)
                        null -> locationProblem ?: stringResource(R.string.calculating_route)
                    }
                    RoutePanel(text, mode, onMode = { mode = it }, onClose = { destination = null }, panel)
                } else if (shown != null) {
                    PlacePanel(shown, onRoute = { routeTo(shown.point) }, onClose = { place = null }, panel)
                }
            }
        }
        if (searching) SearchPanel(search, center, place?.name.orEmpty(), onPlace = ::show, onClose = { searching = false })
    }
}

private val GeoPointSaver = Saver<GeoPoint?, DoubleArray>(
    save = { point -> point?.let { doubleArrayOf(it.lat, it.lon) } },
    restore = { GeoPoint(it[0], it[1]) },
)

private val PlaceSaver = Saver<Place?, ArrayList<Any>>(
    save = { place -> place?.run { arrayListOf(name, kind, district, postcode, point.lat, point.lon) } },
    restore = { Place(it[0] as String, it[1] as String, it[2] as String, it[3] as String, GeoPoint(it[4] as Double, it[5] as Double)) },
)

@Composable
private fun Message(text: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
