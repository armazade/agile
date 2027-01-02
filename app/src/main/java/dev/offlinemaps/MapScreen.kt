package dev.offlinemaps

import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.Channel.Factory.CONFLATED
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MapScreen(
    map: MapSource,
    router: Router,
    search: PlaceSearch,
    gps: GpsPositions,
    region: Region,
    places: PlaceStore,
    rides: RideStore,
    explorer: Explorer,
    openRides: Flow<Unit>,
) {
    val activity = LocalActivity.current!!
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var permitted by remember { mutableStateOf(gps.permitted()) }
    var state by remember { mutableStateOf(GpsState(enabled = true)) }
    var error by remember { mutableStateOf<String?>(null) }

    val ui = rememberSaveable(saver = MapScreenState.Saver) { MapScreenState() }
    var center by remember { mutableStateOf(region.center) }
    val moves = remember { Channel<GeoPoint>(CONFLATED) }
    var panelHeight by remember { mutableIntStateOf(0) }

    LaunchedEffect(permitted) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            permitted = gps.permitted() // may have changed in Android's settings
            if (permitted) gps.updates().collect { state = it }
        }
    }

    LaunchedEffect(openRides) { openRides.collect { ui.openRides() } }

    val recordedNow = RideRecorder.recording.collectAsState().value?.startMs
    val recording = recordedNow != null
    // A ride cut short by a killed app or an empty battery waits for the user to go on or finish it.
    val interrupted by produceState(false, recording, ui.showingRides) {
        value = !recording && withContext(Dispatchers.IO) { rides.unfinished() != null }
    }

    // When a ride ends, also by the button in its notification, show what it added.
    var recordedBefore by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(recordedNow) {
        val ended = recordedBefore.takeIf { it != recordedNow }
        recordedBefore = recordedNow
        // A ride without any reading is dropped, and an interrupted one has not ended.
        if (ended != null && withContext(Dispatchers.IO) { rides.finished().any { it.startMs == ended } }) ui.openRide(ended)
    }

    // All places of the chosen category, together with the choice they are the answer for.
    val answer by produceState<Pair<CategoryOffer, SearchResult>?>(null, ui.category) {
        value = ui.category?.let { it to search.all(it, center) }
    }
    val found = answer?.takeIf { it.first == ui.category }?.second
    val categoryPlaces = remember(found) {
        val offer = answer?.first
        if (offer == null || found !is SearchResult.Found) null
        else PlacesOnMap(offer.category, found.places, fit = offer.area != null)
    }
    val placesShown = categoryPlaces.takeIf { ui.destination == null } // or they would hide the route
    val categoryProblem = when {
        found is SearchResult.Failed -> stringResource(R.string.search_failed, found.reason)
        categoryPlaces?.places?.isEmpty() == true -> stringResource(R.string.nothing_found)
        else -> null
    }

    val settings = remember { activity.getSharedPreferences("map", MODE_PRIVATE) }
    var litUp by remember { mutableStateOf(settings.getBoolean("lit", false)) }
    var rendered by remember { mutableStateOf(false) }
    // Also waits for the map, unless they are needed before that.
    val savedPlaces by places.places.collectAsState()
    val saved = savedPlaces.list
    val savedNeeded = rendered || ui.searching || ui.pin != null
    LaunchedEffect(savedNeeded) { if (savedNeeded) withContext(Dispatchers.IO) { places.load() } }
    val savedAs = ui.place?.let(saved::of)
    val shownPlace = savedAs?.shown ?: ui.place

    val explored by explorer.explored.collectAsState()
    // Waits for the map, so that it is not on screen later. While the rides are open, they do this.
    // The layer menu needs it too, to know whether the explored streets can be shown.
    val needed = litUp || ui.choosingLayer
    LaunchedEffect(rendered, needed, recording, ui.showingRides) {
        if (rendered && needed && !ui.showingRides) explorer.refresh()
    }
    val lit = when (val e = explored) {
        null -> emptyList() // dim from the start, so the map does not go dark later
        is Explored.Found -> e.lit
        is Explored.Failed -> null
    }

    var offer by remember { mutableStateOf<Job?>(null) }

    // The offer to open the settings stays until it is no longer needed.
    LaunchedEffect(permitted, state.enabled) {
        if (permitted && state.enabled) offer?.cancel()
    }

    fun openSaving() {
        when (val s = savedPlaces) {
            null -> Unit // for a moment after the start
            is SavedPlaces.Found -> ui.openSaving()
            is SavedPlaces.Failed -> scope.launch { snackbar.showSnackbar(activity.getString(R.string.saved_failed, s.reason)) }
        }
    }

    fun offerSettings(message: Int, button: Int, intent: Intent) {
        offer?.cancel() // or they would queue up
        offer = scope.launch {
            val result = snackbar.showSnackbar(activity.getString(message), activity.getString(button), withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) activity.startActivity(intent)
        }
    }

    fun follow() {
        if (gps.enabled()) ui.follow()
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
    LaunchedEffect(ui.destination, ui.mode, ui.bikeStyle.takeIf { ui.mode == TravelMode.BIKE }) {
        val to = ui.destination ?: return@LaunchedEffect
        val mode = ui.mode
        val style = ui.bikeStyle
        val from = here ?: ui.start ?: snapshotFlow { here }.filterNotNull().first()
        ui.routeStarted(from)
        ui.routeFinished(to, mode, style, router.route(from, to, mode, style))
    }

    // A route needs the position, so ask for whatever is missing.
    fun askForPosition() {
        if (!permitted) {
            followOnceAllowed = false
            askPermission.launch(GpsPositions.PERMISSIONS)
        } else if (!gps.enabled()) {
            offerSettings(R.string.location_off, R.string.turn_on, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    BackHandler(enabled = ui.canGoBack) { ui.back() }

    // Without the keyboard, which only covers the map while searching.
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val panelPadding = with(LocalDensity.current) { if (ui.pin != null) panelHeight.toDp() else 0.dp }

    Box(Modifier.fillMaxSize()) {
        map.Map(
            position = position,
            following = ui.following && !outside,
            pin = ui.pin,
            routes = ui.routes,
            chosen = ui.chosen,
            lines = emptyList(),
            // While a category is shown, all of the map is dim, also the explored streets.
            lit = if (placesShown != null) emptyList() else lit.takeIf { litUp },
            places = placesShown,
            saved = saved,
            moves = remember { moves.receiveAsFlow() },
            onCenter = { center = it },
            onFollowingLost = ui::stopFollowing,
            onLongPress = {
                ui.longPress(it)
                askForPosition()
            },
            onPlace = { scope.launch { ui.tapped(saved.of(it)?.shown ?: search.complete(it)) } },
            onRoute = ui::choose,
            onError = { error = it },
            onRendered = { rendered = true },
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
            val message = error ?: categoryProblem ?: locationProblem.takeIf { ui.following && permitted && state.enabled && !ui.waiting }
            Column(Modifier.align(Alignment.TopCenter).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SearchBar(
                    shownPlace?.title ?: ui.category?.label(),
                    if (ui.place != null) ui.place?.category else ui.category?.category,
                    onOpen = ui::openSearch,
                    onClear = ui::clear,
                    Modifier,
                )
                if (message != null) Message(message, Modifier.padding(top = 12.dp))
            }

            Column(Modifier.align(Alignment.BottomCenter)) {
                val active = ui.following && position != null && !outside
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    ExtendedFloatingActionButton(
                        onClick = ui::openRides,
                        containerColor = if (recording || interrupted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surface,
                        contentColor = if (recording || interrupted) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        val label = when {
                            recording -> R.string.recording_ride
                            interrupted -> R.string.ride_interrupted
                            else -> R.string.record_ride
                        }
                        Text(stringResource(label))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LayerPicker(
                            shown = if (litUp && lit != null) MapLayer.EXPLORED else MapLayer.MAP,
                            problem = (explored as? Explored.Failed)?.reason,
                            open = ui.choosingLayer,
                            onOpen = {
                                ui.openLayers()
                                // Opening the menu only starts this by itself while the normal map is chosen.
                                if (litUp && lit == null) scope.launch { explorer.refresh() }
                            },
                            onPick = {
                                litUp = it == MapLayer.EXPLORED
                                settings.edit().putBoolean("lit", litUp).apply()
                                ui.closeLayers()
                            },
                            onClose = ui::closeLayers,
                        )
                        FloatingActionButton(
                            onClick = {
                                followOnceAllowed = true
                                if (permitted) follow() else askPermission.launch(GpsPositions.PERMISSIONS)
                            },
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.show_my_location))
                        }
                    }
                }
                SnackbarHost(snackbar)
                Text(
                    map.attribution,
                    Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
                val panel = Modifier.fillMaxWidth().onSizeChanged { panelHeight = it.height }.padding(12.dp)
                if (ui.destination != null) {
                    val text = when (val r = ui.result) {
                        is RouteResult.Found -> ui.route?.summary().orEmpty()
                        RouteResult.NotFound -> stringResource(R.string.no_route)
                        is RouteResult.Failed -> stringResource(R.string.routing_failed, r.reason)
                        null -> locationProblem ?: stringResource(R.string.calculating_route)
                    }
                    RoutePanel(
                        text, ui.routes, ui.chosen, ui::choose, ui.mode, ui::changeMode, ui.bikeStyle, ui::changeBikeStyle,
                        onSave = if (ui.place == null) ::openSaving else null, onClose = ui::closeRoute, panel,
                    )
                } else if (shownPlace != null) {
                    val route = {
                        ui.routeToPlace()
                        askForPosition()
                    }
                    PlacePanel(shownPlace, savedAs?.group, onSave = ::openSaving, onRoute = route, onClose = ui::closePlace, panel)
                }
            }
        }
        val show = { found: Place, of: CategoryOffer? ->
            ui.show(found, of)
            moves.trySend(found.point)
            Unit
        }
        // Keeps what was typed while the saved places are open, until the search is closed.
        val searchState = rememberSaveableStateHolder()
        LaunchedEffect(ui.searching) { if (!ui.searching) searchState.removeState("search") }
        if (ui.showingSaved) {
            SavedPanel(places, center, onPlace = { show(it, null) }, onClose = ui::closeSaved)
        } else if (ui.searching) {
            val listed = ui.category.takeIf { ui.place == null }
            searchState.SaveableStateProvider("search") { SearchPanel(
                search, center, shownPlace?.name ?: listed?.label().orEmpty(), listed, saved,
                onPlace = show, onCategory = ui::showCategory, onSaved = ui::openSaved, onClose = ui::closeSearch,
            ) }
        }
        val toSave = ui.toSave
        if (ui.saving && toSave != null && savedPlaces is SavedPlaces.Found) {
            SaveDialog(toSave, saved, places, search, onSaved = { ui.placeSaved(toSave, it) }, onClose = ui::closeSaving)
        }
        if (ui.showingRides) RidesPanel(
            rides, explorer, region, gps,
            open = ui.openRide, onOpen = ui::openRide, onCloseRide = ui::closeRide, onClose = ui::closeRides,
        )
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
