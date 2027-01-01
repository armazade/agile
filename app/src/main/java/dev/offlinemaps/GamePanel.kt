package dev.offlinemaps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The streak, the badges and the personal records. [longest] is the longest ride, once it is known. */
@Composable
fun GamePanel(explored: Explored.Found, longest: RideLength?, modifier: Modifier) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val streak = remember(explored, today, zone) { streakOf(explored.rides, today, zone) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text(
                if (streak.current > 0) pluralStringResource(R.plurals.streak, streak.current, streak.current) else stringResource(R.string.no_streak),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(if (streak.safe) R.string.streak_safe else if (streak.current > 0) R.string.streak_open else R.string.streak_start),
                color = quiet,
            )
        }
        Badges(explored.districts)
        val ride = remember(explored) { bestRide(explored.rides) }
        val week = remember(explored, zone) { bestWeek(explored.rides, zone) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (longest != null || ride != null) Text(stringResource(R.string.records), style = MaterialTheme.typography.titleMedium)
            longest?.let { Record(stringResource(R.string.longest_ride), distanceText(it.meters), rideDay(it.ride.startMs)) }
            ride?.let { Record(stringResource(R.string.best_ride), distanceText(it.meters), rideDay(it.startMs)) }
            week?.let { (monday, meters) ->
                Record(stringResource(R.string.best_week), distanceText(meters), stringResource(R.string.week_of, dayText(monday)))
            }
            if (streak.longest > 0) Record(
                stringResource(R.string.longest_streak),
                pluralStringResource(R.plurals.weeks, streak.longest, streak.longest),
            )
        }
    }
}

/** How many districts have which badge, and the one that is closest. */
@Composable
private fun Badges(districts: List<DistrictScore>) {
    val earned = districts.mapNotNull { badgeFor(it.riddenMeters, it.meters) }.groupingBy { it }.eachCount()
    val next = nextBadge(districts)
    if (earned.isEmpty() && next == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.badges), style = MaterialTheme.typography.titleMedium)
        for ((badge, count) in earned.toSortedMap(reverseOrder())) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BadgeMark(badge)
                Text(pluralStringResource(R.plurals.districts, count, count))
            }
        }
        if (next != null) Text(
            stringResource(R.string.next_badge, next.badge.percent, next.district, distanceText(next.metersToGo)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Record(name: String, value: String, date: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name)
            if (date != null) Text(date, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Text(value, fontWeight = FontWeight.Medium)
    }
}

/** For example "50%" on silver. */
@Composable
fun BadgeMark(badge: Badge, modifier: Modifier = Modifier) {
    val color = when (badge) {
        Badge.QUARTER -> Color(0xFFE0A878) // bronze
        Badge.HALF -> Color(0xFFC9CED4) // silver
        Badge.THREE_QUARTERS -> Color(0xFFF5C842) // gold
        Badge.ALL -> Color(0xFF7FD6C2)
    }
    Surface(modifier, shape = CircleShape, color = color, contentColor = Color.Black) {
        Text(
            stringResource(R.string.badge_percent, badge.percent),
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

private fun rideDay(startMs: Long) = dayText(Instant.ofEpochMilli(startMs).atZone(ZoneId.systemDefault()).toLocalDate())

private fun dayText(day: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)
