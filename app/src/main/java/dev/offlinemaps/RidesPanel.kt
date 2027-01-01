package dev.offlinemaps

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.DateFormat
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Rides(val finished: List<Ride>, val interrupted: Ride?)

/** Why recording cannot start, with the settings screen that helps. */
private enum class Obstacle(@param:StringRes val text: Int, val settings: String) {
    PERMISSION(R.string.precise_location_needed, Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
    LOCATION_OFF(R.string.location_off, Settings.ACTION_LOCATION_SOURCE_SETTINGS),
}

/**
 * Covers the map: starts and stops recording, shows how much is explored and the game, and lists the rides. The summary of
 * the ride that started at [open] is shown on top; [onOpen] asks for that and [onCloseRide] ends it.
 */
@Composable
fun RidesPanel(
    rides: RideStore,
    explorer: Explorer,
    region: Region,
    gps: GpsPositions,
    open: Long?,
    onOpen: (Long) -> Unit,
    onCloseRide: () -> Unit,
    onClose: () -> Unit,
) {
    val activity = LocalActivity.current!!
    val scope = rememberCoroutineScope()
    val recording by RideRecorder.recording.collectAsState()
    var changes by remember { mutableIntStateOf(0) }
    val idle = recording == null
    val saved by produceState<Rides?>(null, idle, changes) {
        value = withContext(Dispatchers.IO) { Rides(rides.finished(), if (idle) rides.unfinished() else null) }
    }
    // Keeps the last score while a new ride is being matched.
    val explored by explorer.explored.collectAsState()
    LaunchedEffect(saved) { if (saved != null) explorer.refresh() }
    val longest by produceState<RideLength?>(null, saved) { value = withContext(Dispatchers.IO) { rides.longest() } }
    var showingDistricts by remember { mutableStateOf(false) }
    var obstacle by remember { mutableStateOf<Obstacle?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Ride?>(null) }

    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        obstacle = when {
            !gps.precise() -> Obstacle.PERMISSION
            !gps.enabled() -> Obstacle.LOCATION_OFF
            else -> null
        }
        if (obstacle == null) RideRecorder.start(activity)
    }
    fun start() {
        message = null
        ask.launch(GpsPositions.PERMISSIONS + if (Build.VERSION.SDK_INT >= 33) arrayOf(POST_NOTIFICATIONS) else emptyArray())
    }

    // Closing this screen does not stop [work], it only hides the result.
    fun inBackground(work: () -> String) {
        message = null
        busy = true
        scope.launch {
            message = withContext(Dispatchers.IO) { work() }
            busy = false
            changes++
        }
    }
    fun count(plural: Int, n: Int) = activity.resources.getQuantityString(plural, n, n)

    val export = rememberLauncherForActivityResult(CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) inBackground {
            try {
                val out = activity.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                count(R.plurals.rides_exported, rides.exportGpx(out))
            } catch (e: IOException) {
                activity.getString(R.string.export_failed, e.message.orEmpty())
            }
        }
    }
    val import = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) inBackground {
            try {
                val input = activity.contentResolver.openInputStream(uri) ?: throw IOException()
                val result = input.use(rides::importGpx)
                listOfNotNull(
                    result.error?.let { activity.getString(R.string.import_failed, it) },
                    count(R.plurals.rides_imported, result.added),
                    if (result.known > 0) count(R.plurals.rides_known, result.known) else null,
                    if (result.untimed > 0) count(R.plurals.tracks_untimed, result.untimed) else null,
                ).joinToString("\n")
            } catch (e: IOException) {
                activity.getString(R.string.import_failed, e.message.orEmpty())
            }
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(WindowInsets.safeDrawing.asPaddingValues())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.close_rides)) }
                Text(stringResource(R.string.bike_rides), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val now = recording
                val interrupted = saved?.interrupted
                if (now != null) {
                    RecordingStatus(now, gps)
                    Button({ RideRecorder.stop(activity) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.stop_recording)) }
                } else if (interrupted != null) {
                    Text(stringResource(R.string.ride_was_interrupted, rideDate(interrupted)))
                    Button(::start, Modifier.fillMaxWidth()) { Text(stringResource(R.string.continue_ride)) }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { rides.finish() }
                                changes++
                                onOpen(interrupted.startMs)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.finish_ride)) }
                } else if (saved != null) {
                    Button(::start, Modifier.fillMaxWidth()) { Text(stringResource(R.string.start_recording)) }
                }
                if (now == null) obstacle?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(it.text), Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton({
                            val app = if (it == Obstacle.PERMISSION) Uri.fromParts("package", activity.packageName, null) else null
                            activity.startActivity(Intent(it.settings, app))
                        }) { Text(stringResource(R.string.settings)) }
                    }
                }
                if (remember(idle) { activity.getSystemService(PowerManager::class.java).isPowerSaveMode }) {
                    Text(stringResource(R.string.battery_saver_warning), color = MaterialTheme.colorScheme.error)
                }
            }
            HorizontalDivider()
            LazyColumn(Modifier.weight(1f)) {
                val list = saved?.finished ?: return@LazyColumn
                if (list.isEmpty()) item {
                    Text(stringResource(R.string.no_rides), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (list.isNotEmpty()) exploredItems(explored, region, showingDistricts) { showingDistricts = !showingDistricts }
                (explored as? Explored.Found)?.takeIf { list.isNotEmpty() }?.let {
                    item("game") {
                        GamePanel(it, longest, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
                        HorizontalDivider()
                    }
                }
                items(list, key = Ride::startMs) { ride ->
                    RideRow(rides, ride, onOpen = { onOpen(ride.startMs) }, onDelete = { deleting = ride })
                }
            }
            HorizontalDivider()
            message?.let { Text(it, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
            Row(Modifier.padding(horizontal = 4.dp)) {
                TextButton({ import.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.import_rides)) }
                TextButton(
                    onClick = { export.launch("rides-${LocalDate.now()}.gpx") },
                    enabled = !busy && !saved?.finished.isNullOrEmpty(),
                ) { Text(stringResource(R.string.export_rides)) }
            }
        }
    }

    saved?.finished?.find { it.startMs == open }?.let { ride ->
        RideDialog(ride, rides, explorer, onCheck = { RideCheckActivity.show(activity, ride) }, onClose = onCloseRide)
    }

    deleting?.let { ride ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_ride_question)) },
            text = { Text(stringResource(R.string.delete_ride_warning, rideDate(ride))) },
            confirmButton = {
                TextButton({
                    deleting = null
                    scope.launch {
                        withContext(Dispatchers.IO) { rides.delete(ride) }
                        changes++
                    }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The score for the whole city, and below it every district once [open]. */
private fun LazyListScope.exploredItems(explored: Explored?, region: Region, open: Boolean, onToggle: () -> Unit) {
    item("explored") {
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp)) {
            when (explored) {
                null -> Text(stringResource(R.string.counting_rides))
                is Explored.Failed -> Text(stringResource(R.string.explored_failed, explored.reason), color = MaterialTheme.colorScheme.error)
                is Explored.Found -> {
                    Text(
                        stringResource(R.string.explored_share, percentText(explored.riddenMeters, explored.meters), region.displayName),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val color = MaterialTheme.colorScheme.onSurfaceVariant
                    Text(stringResource(R.string.explored_distance, explored.riddenMeters / 1000, explored.meters / 1000), color = color)
                    if (explored.uncounted > 0) Text(
                        pluralStringResource(R.plurals.rides_uncounted, explored.uncounted, explored.uncounted),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Text(stringResource(if (open) R.string.hide_districts else R.string.show_districts), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    // The untouched ones follow by name.
    val districts = (explored as? Explored.Found)?.districts.orEmpty()
        .sortedWith(compareByDescending<DistrictScore> { it.share }.thenBy { it.name })
    if (open) items(districts, key = DistrictScore::name) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it.name, Modifier.weight(1f))
                badgeFor(it.riddenMeters, it.meters)?.let { badge -> BadgeMark(badge) }
                Text(percentText(it.riddenMeters, it.meters))
            }
            LinearProgressIndicator({ it.share.toFloat() }, Modifier.fillMaxWidth().padding(vertical = 4.dp), drawStopIndicator = {})
            Text(
                stringResource(R.string.district_distance, it.riddenMeters / 1000, it.meters / 1000),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    item("explored end") { HorizontalDivider() }
}

private val DistrictScore.share get() = if (meters > 0) riddenMeters / meters else 0.0

/** By default with two decimals below 1 %, where a single ride would otherwise change nothing, but a plain 0 %. */
fun percentText(part: Double, whole: Double, decimals: Int? = null): String {
    val share = if (whole > 0) part / whole else 0.0
    val format = NumberFormat.getPercentInstance()
    format.minimumFractionDigits = decimals ?: if (share == 0.0) 0 else if (share < 0.01) 2 else 1
    format.maximumFractionDigits = format.minimumFractionDigits
    return format.format(share)
}

/** How long the ride has been going, and whether GPS works. */
@Composable
private fun RecordingStatus(recording: Recording, gps: GpsPositions) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val last = recording.last
    Column {
        Text(
            stringResource(R.string.recording_for, durationText((now - recording.startMs) / 1000.0)),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            when {
                !remember(now) { gps.enabled() } -> stringResource(R.string.location_off)
                last == null -> stringResource(R.string.waiting_for_gps)
                else -> stringResource(R.string.last_reading, ((now - last.timeMs) / 1000).coerceAtLeast(0), last.accuracy.toInt())
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RideRow(rides: RideStore, ride: Ride, onOpen: () -> Unit, onDelete: () -> Unit) {
    val summary by produceState<RideSummary?>(null, ride) { value = withContext(Dispatchers.IO) { rides.summary(ride) } }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(rideDate(ride), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary?.let { "${distanceText(it.meters)} · ${durationText(it.seconds)}" }.orEmpty(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        IconButton(onDelete) { Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete_ride)) }
    }
}

fun rideDate(ride: Ride): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ride.startMs))
