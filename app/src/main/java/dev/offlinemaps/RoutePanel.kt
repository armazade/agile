package dev.offlinemaps

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@get:StringRes
private val TravelMode.label get() = when (this) {
    TravelMode.WALK -> R.string.walk
    TravelMode.BIKE -> R.string.bike
    TravelMode.CAR -> R.string.car
}

@get:StringRes
private val BikeStyle.label get() = when (this) {
    BikeStyle.QUIET -> R.string.bike_quiet
    BikeStyle.FAST -> R.string.bike_fast
}

/**
 * Shows [text], the time and distance or why there is none yet, and lets the user choose between [routes] and change
 * the mode, and the style when that is the bike.
 * [onSave] saves the destination; null if it is a place, which has its own button for that.
 */
@Composable
fun RoutePanel(
    text: String,
    routes: List<Route>,
    chosen: Int,
    onChoose: (Int) -> Unit,
    mode: TravelMode,
    onMode: (TravelMode) -> Unit,
    style: BikeStyle,
    onStyle: (BikeStyle) -> Unit,
    onSave: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.large, shadowElevation = 4.dp) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (onSave != null) SaveButton(false, onSave)
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_route)) }
            }
            if (routes.size > 1) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 8.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    routes.forEachIndexed { i, route ->
                        RouteCard(route, routes.first(), i == chosen, Modifier.weight(1f).fillMaxHeight()) { onChoose(i) }
                    }
                }
            }
            val modes = @Composable { m: Modifier -> Choice(TravelMode.entries, mode, { it.label }, onMode, m) }
            val styles = @Composable { m: Modifier -> Choice(BikeStyle.entries, style, { it.label }, onStyle, m) }
            BoxWithConstraints {
                when {
                    mode != TravelMode.BIKE -> modes(Modifier.fillMaxWidth())
                    // In landscape there is no height for two rows.
                    maxWidth >= 560.dp -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        modes(Modifier.weight(3f))
                        styles(Modifier.weight(2f))
                    }
                    else -> Column {
                        modes(Modifier.fillMaxWidth())
                        styles(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> Choice(items: List<T>, selected: T, label: (T) -> Int, onSelect: (T) -> Unit, modifier: Modifier) {
    SingleChoiceSegmentedButtonRow(modifier) {
        items.forEachIndexed { index, item ->
            SegmentedButton(
                selected = item == selected,
                onClick = { onSelect(item) },
                shape = SegmentedButtonDefaults.itemShape(index, items.size),
            ) { Text(stringResource(label(item))) }
        }
    }
}

/** The total of [suggested] itself, and for any other [route] how it differs from that. */
@Composable
private fun RouteCard(route: Route, suggested: Route, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.selectable(chosen, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) colors.secondaryContainer else colors.surface,
        border = BorderStroke(1.dp, if (chosen) colors.primary else colors.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            val difference = route.comparedTo(suggested)
            val isSuggested = route === suggested
            Text(
                if (isSuggested) stringResource(R.string.suggested_route) else difference.timeText(),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(if (isSuggested) route.summary() else difference.lengthText(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** For example "+4 min". */
@Composable
private fun RouteDifference.timeText(): String {
    val text = durationText(minutes.absoluteValue * 60.0)
    return when {
        minutes > 0 -> stringResource(R.string.slower, text)
        minutes < 0 -> stringResource(R.string.faster, text)
        else -> stringResource(R.string.same_time)
    }
}

/** For example "1.2 km shorter". */
@Composable
private fun RouteDifference.lengthText(): String {
    val text = distanceText(meters.absoluteValue.toDouble())
    return when {
        meters > 0 -> stringResource(R.string.longer, text)
        meters < 0 -> stringResource(R.string.shorter, text)
        else -> stringResource(R.string.same_length)
    }
}

/** For example "1 h 5 min · 8.7 km". */
@Composable
fun Route.summary(): String = "${durationText(minutes * 60.0)} · ${distanceText(meters)}"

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
    val shown = shownMeters(meters)
    return if (shown < 1000) stringResource(R.string.meters, shown) else stringResource(R.string.kilometers, shown / 1000.0)
}
