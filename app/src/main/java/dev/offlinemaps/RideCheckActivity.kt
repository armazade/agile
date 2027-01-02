package dev.offlinemaps

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

/**
 * E0 spike, throwaway: matches a ride and compares the result with the ride as remembered. It
 * goes away once the E0 check has passed, so its texts are not in strings.xml.
 */
class RideCheckActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        val app = application as OfflineMapsApp
        val ride = app.rides.finished().find { it.startMs == intent.getLongExtra(RIDE, 0) } ?: return finish()
        val map = MapLibreSource(app, app.region, app.mapsDir)
        setContent {
            MaterialTheme(lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { RideCheck(app.rides, ride, map, app.matcher) }
            }
        }
    }

    companion object {
        private const val RIDE = "ride"

        fun show(context: Context, ride: Ride) {
            context.startActivity(Intent(context, RideCheckActivity::class.java).putExtra(RIDE, ride.startMs))
        }
    }
}

@Composable
private fun ComponentActivity.RideCheck(rides: RideStore, ride: Ride, map: MapSource, matcher: TrackMatcher) {
    var fixes by remember { mutableStateOf<List<Fix>>(emptyList()) }
    var track by remember { mutableStateOf<Track?>(null) }
    var result by remember { mutableStateOf<MatchResult?>(null) }
    var airplane by remember { mutableStateOf(false) }
    LaunchedEffect(ride) {
        val read = withContext(Dispatchers.IO) {
            val all = rides.read(ride)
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
        withContext(Dispatchers.IO) { rides.report(ride).writeText(report + "\n") }
    }

    Column(Modifier.fillMaxSize()) {
        map.Map(
            position = null, following = false, pin = null, routes = emptyList(), chosen = 0, lines = lines, lit = null, places = null, saved = emptyList(),
            moves = remember { moves.receiveAsFlow() },
            onCenter = {}, onFollowingLost = {}, onLongPress = {}, onPlace = {}, onRoute = {}, onError = { Log.w("Ride", it) }, onRendered = {},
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
