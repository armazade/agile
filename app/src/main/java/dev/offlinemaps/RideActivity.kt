package dev.offlinemaps

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

/**
 * E0 spike, throwaway: record a ride, match it, and check the result against the ride as
 * remembered. Texts are not in strings.xml because this screen goes away with E1.
 */
class RideActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        val app = application as OfflineMapsApp
        val map = MapLibreSource(app, app.region, app.mapsDir)
        val gps = GpsPositions(applicationContext)
        setContent {
            MaterialTheme(lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var shown by remember { mutableStateOf<File?>(null) }
                    BackHandler(enabled = shown != null) { shown = null }
                    val file = shown
                    if (file == null) RideList(gps) { shown = it } else RideCheck(file, map, app.matcher)
                }
            }
        }
    }
}

@Composable
private fun ComponentActivity.RideList(gps: GpsPositions, onOpen: (File) -> Unit) {
    val recording by RideRecorder.recording.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    val power = remember { getSystemService(PowerManager::class.java) }

    fun start() {
        problem = when {
            checkSelfPermission(ACCESS_FINE_LOCATION) != PERMISSION_GRANTED -> "Precise location is needed to record a ride."
            !gps.enabled() -> "Location is turned off."
            else -> null
        }
        if (problem == null) RideRecorder.start(this)
    }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { start() }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Text("Bike rides", style = MaterialTheme.typography.headlineMedium)
        val now = recording
        if (now == null) {
            Button(
                onClick = {
                    val notifications = if (Build.VERSION.SDK_INT >= 33) arrayOf(POST_NOTIFICATIONS) else emptyArray()
                    ask.launch(GpsPositions.PERMISSIONS + notifications)
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            ) { Text("Start recording") }
            if (power.isPowerSaveMode) Text("Battery saver is on. It may stop GPS while the screen is off.")
        } else {
            var time by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { time = System.currentTimeMillis(); delay(1000) } }
            val last = now.last
            Text(
                "Recording for ${(time - now.startMs) / 60_000} min · ${now.fixes} readings\n" +
                    if (last == null) "Waiting for GPS…" else "Last ${(time - last.timeMs) / 1000} s ago, accurate to ${last.accuracy.toInt()} m",
                Modifier.padding(top = 16.dp),
            )
            Button({ RideRecorder.stop(this@RideList) }, Modifier.fillMaxWidth().padding(vertical = 16.dp)) { Text("Stop recording") }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        // Read again whenever a recording starts or stops.
        val rides = remember(now == null) {
            RideRecorder.ridesDir(this@RideList).listFiles { f -> f.extension == "csv" }.orEmpty().sortedDescending()
        }
        LazyColumn {
            items(rides.filter { it.nameWithoutExtension != now?.startMs?.toString() }) { ride ->
                val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(ride.nameWithoutExtension.toLongOrNull() ?: 0))
                Text(date, Modifier.fillMaxWidth().clickable { onOpen(ride) }.padding(vertical = 14.dp))
            }
        }
    }
}

@Composable
private fun ComponentActivity.RideCheck(file: File, map: MapSource, matcher: TrackMatcher) {
    var fixes by remember { mutableStateOf<List<Fix>>(emptyList()) }
    var track by remember { mutableStateOf<Track?>(null) }
    var result by remember { mutableStateOf<MatchResult?>(null) }
    var airplane by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        val read = withContext(Dispatchers.IO) {
            val all = file.readLines().mapNotNull(Fix::parse)
            all to trackOf(all)
        }
        fixes = read.first
        track = read.second
        airplane = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        result = matcher.match(read.second)
    }

    val matched = result as? MatchResult.Matched
    val stretches = remember(matched) { matched?.pieces?.stretches().orEmpty() }
    var wrong by remember { mutableStateOf(emptySet<Int>()) }
    val moves = remember { Channel<GeoPoint>(Channel.CONFLATED) }

    val lines = remember(track, stretches, wrong) {
        fun shapes(keep: (Int) -> Boolean) =
            stretches.filterIndexed { i, _ -> keep(i) }.flatMap { it.pieces }.map { it.points }.filter { it.size > 1 }
        val raw = track?.parts.orEmpty()
        // The ride comes first, because the camera shows the first line, but thin enough to see what is on top.
        listOf(MapLine(raw, RAW, 9f), MapLine(shapes { it !in wrong }, MATCHED, 4f), MapLine(shapes { it in wrong }, WRONG, 4f))
            .takeIf { raw.isNotEmpty() }.orEmpty()
    }

    val report = track?.let { report(fixes, it, result, airplane, stretches.filterIndexed { i, _ -> i in wrong }.sumOf(Stretch::meters)) }
    LaunchedEffect(report, matched) {
        if (report == null || matched == null) return@LaunchedEffect
        Log.i("Ride", report.replace("\n", " | "))
        withContext(Dispatchers.IO) { File(file.path.removeSuffix("csv") + "txt").writeText(report + "\n") }
    }

    Column(Modifier.fillMaxSize()) {
        map.Map(
            position = null, following = false, pin = null, route = null, lines = lines,
            moves = remember { moves.receiveAsFlow() },
            onCenter = {}, onFollowingLost = {}, onLongPress = {}, onError = { Log.w("Ride", it) },
            padding = PaddingValues(top = 24.dp),
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Text(map.attribution, style = MaterialTheme.typography.labelSmall)
        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
            item {
                Text(report ?: "Reading the ride…", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                if (matched != null) Text(
                    "Orange: GPS. Blue: matched. Tap a street to see it, tick it if you did not ride there. " +
                        "A bike path beside the road you rode on counts as right.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            itemsIndexed(stretches) { i, stretch ->
                Row(Modifier.clickable { moves.trySend(stretch.middle) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i in wrong, { wrong = if (it) wrong + i else wrong - i })
                    Text(stretch.label, Modifier.weight(1f))
                    Text("${stretch.meters.toInt()} m")
                }
            }
            item { Text("", Modifier.safeDrawingPadding()) }
        }
    }
}

/** Everything the E0 check asks for, on screen and in a file next to the ride. */
private fun report(fixes: List<Fix>, track: Track, result: MatchResult?, airplane: Boolean, wrongMeters: Double): String {
    val steps = fixes.zipWithNext { a, b -> (b.timeMs - a.timeMs) / 1000.0 }
    val minutes = if (fixes.isEmpty()) 0.0 else (fixes.last().timeMs - fixes.first().timeMs) / 60_000.0
    // Over time, not over readings: missing readings with the screen off must not count as screen on.
    val offSeconds = fixes.zipWithNext().sumOf { (a, b) -> if (!a.screenOn && !b.screenOn) (b.timeMs - a.timeMs) / 1000.0 else 0.0 }
    val gapMeters = track.gaps.sumOf(Gap::meters)
    fun f(format: String, vararg args: Any) = String.format(Locale.ROOT, format, *args)
    return buildString {
        appendLine(f("Ride: %.1f km, %.0f min, %d readings, screen off %.0f min", track.meters / 1000, minutes, fixes.size, offSeconds / 60))
        append(f("Longest pause between readings: %.0f s. Gaps: %d, %.0f m", steps.maxOrNull() ?: 0.0, track.gaps.size, gapMeters))
        when (result) {
            null -> append("\nMatching…")
            is MatchResult.Failed -> append("\nMatching failed: ${result.reason}")
            is MatchResult.Matched -> {
                val matched = result.pieces.sumOf { it.meters }
                appendLine(f("\nMatched: %.1f km in %d ms, airplane mode %s", matched / 1000, result.millis, if (airplane) "on" else "OFF"))
                val total = track.meters + gapMeters
                val bad = wrongMeters + result.missingMeters + gapMeters
                append(f("Wrong %.0f m + not matched %.0f m + gaps %.0f m = %.1f%% (limit about 5%%)", wrongMeters, result.missingMeters, gapMeters, 100 * bad / total))
            }
        }
    }
}

private val RAW = Color.rgb(0xf5, 0x9e, 0x0b)
private val MATCHED = Color.rgb(0x25, 0x63, 0xeb)
private val WRONG = Color.rgb(0xdc, 0x26, 0x26)
