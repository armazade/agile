package dev.offlinemaps

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Gained {
    data object Counting : Gained
    data object Unknown : Gained
    data class Known(val gain: RideGain) : Gained
}

/** What [ride] added to the rides before it: new streets, badges, records, and the districts that went up. */
@Composable
fun RideDialog(ride: Ride, rides: RideStore, explorer: Explorer, onCheck: () -> Unit, onClose: () -> Unit) {
    val summary by produceState<RideSummary?>(null, ride) { value = withContext(Dispatchers.IO) { rides.summary(ride) } }
    val gained by produceState<Gained>(Gained.Counting, ride) {
        value = explorer.gain(ride)?.let(Gained::Known) ?: Gained.Unknown
    }
    val longest by produceState(false, ride) {
        value = withContext(Dispatchers.IO) {
            val before = rides.longest(ride.startMs)
            before != null && rides.summary(ride).meters > before.meters
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(rideDate(ride)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary?.let { Text("${distanceText(it.meters)} · ${durationText(it.seconds)}") }
                if (longest) Record(R.string.new_longest_ride)
                when (val g = gained) {
                    Gained.Counting -> Text(stringResource(R.string.counting_rides))
                    Gained.Unknown -> Text(stringResource(R.string.ride_uncounted), color = MaterialTheme.colorScheme.error)
                    is Gained.Known -> Gain(g.gain)
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onCheck) { Text(stringResource(R.string.check_ride)) } },
    )
}

@Composable
private fun Record(@StringRes text: Int) = Text(stringResource(text), color = MaterialTheme.colorScheme.primary)

@Composable
private fun Gain(gain: RideGain) {
    if (gain.districts.isEmpty()) {
        Text(stringResource(R.string.no_new_streets))
        return
    }
    Text(
        stringResource(R.string.new_streets, distanceText(gain.newMeters)),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium,
    )
    if (gain.record) Record(R.string.new_best_ride)
    for (district in gain.districts) district.newBadge?.let { badge ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BadgeMark(badge)
            Text(stringResource(R.string.new_badge, district.name), color = MaterialTheme.colorScheme.onSurface)
        }
    }
    for (district in gain.districts.sortedByDescending { it.after - it.before }) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(district.name, color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                // Always two decimals, or a small step could read "1.2% → 1.2%".
                val (before, after) = percentText(district.before, district.meters, 2) to percentText(district.after, district.meters, 2)
                Text(stringResource(R.string.share_change, before, after))
                Text("+" + distanceText(district.after - district.before))
            }
        }
    }
}
