package dev.offlinemaps

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@get:StringRes
private val TravelMode.label get() = when (this) {
    TravelMode.WALK -> R.string.walk
    TravelMode.BIKE -> R.string.bike
    TravelMode.CAR -> R.string.car
}

/**
 * Shows [text], the time and distance or why there is none yet, and lets the user change the mode.
 * [onSave] saves the destination; null if it is a place, which has its own button for that.
 */
@Composable
fun RoutePanel(text: String, mode: TravelMode, onMode: (TravelMode) -> Unit, onSave: (() -> Unit)?, onClose: () -> Unit, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, shadowElevation = 4.dp) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (onSave != null) SaveButton(false, onSave)
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_route)) }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                TravelMode.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = item == mode,
                        onClick = { onMode(item) },
                        shape = SegmentedButtonDefaults.itemShape(index, TravelMode.entries.size),
                    ) { Text(stringResource(item.label)) }
                }
            }
        }
    }
}

/** For example "1 h 5 min · 8.7 km". */
@Composable
fun Route.summary(): String = "${durationText(seconds.coerceAtLeast(60.0))} · ${distanceText(meters)}"

/** For example "12 min" or "1 h 5 min". */
@Composable
fun durationText(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt()
    return if (minutes < 60) stringResource(R.string.minutes, minutes)
    else stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
}

/** For example "350 m" or "8.7 km". */
@Composable
fun distanceText(meters: Double): String {
    val tens = (meters / 10).roundToInt() * 10
    return if (tens < 1000) stringResource(R.string.meters, tens) else stringResource(R.string.kilometers, meters / 1000)
}
