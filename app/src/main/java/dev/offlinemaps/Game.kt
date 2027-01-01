package dev.offlinemaps

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters.previousOrSame

/*
 * The rules of the game. Nothing is stored: badges, streaks and records always follow from the rides.
 * None of them may reward speed, because this is played in traffic.
 */

/** Earned for exploring [percent] of a district. */
enum class Badge(val percent: Int) { QUARTER(25), HALF(50), THREE_QUARTERS(75), ALL(100) }

/** The highest badge for [riddenMeters] of a district of [meters]; null below the first one. */
fun badgeFor(riddenMeters: Double, meters: Double): Badge? =
    if (meters <= 0) null else Badge.entries.lastOrNull { riddenMeters >= it.metersOf(meters) }

/** The badge a ride earned in this district. If it passed two at once, the higher one. */
val DistrictGain.newBadge get() = badgeFor(after, meters).takeIf { it != badgeFor(before, meters) }

/** The badge with the fewest kilometres still to go. */
data class NextBadge(val district: String, val badge: Badge, val metersToGo: Double)

/** Only looks at districts where something was ridden; null if there are none, or all of them are complete. */
fun nextBadge(districts: List<DistrictScore>): NextBadge? = districts.filter { it.riddenMeters > 0 }.mapNotNull { district ->
    val next = Badge.entries.find { district.riddenMeters < it.metersOf(district.meters) } ?: return@mapNotNull null
    NextBadge(district.name, next, next.metersOf(district.meters) - district.riddenMeters)
}.minByOrNull { it.metersToGo }

/** Half a metre less than the exact share, because a sum of many lengths is not exact. */
private fun Badge.metersOf(districtMeters: Double) = districtMeters * percent / 100 - 0.5

/** How many metres of new streets the ride that started at [startMs] added to those before it. */
data class NewStreets(val startMs: Long, val meters: Double)

/** Weeks in a row with a new street. The [current] streak is only [safe] once this week has one too. */
data class Streak(val current: Int, val longest: Int, val safe: Boolean)

/** A streak goes on until a whole week has passed without a new street, so it is not lost on a Monday. */
fun streakOf(rides: List<NewStreets>, today: LocalDate, zone: ZoneId): Streak {
    val weeks = metersByWeek(rides, zone).keys
    fun endingIn(week: LocalDate) = generateSequence(week) { it.minusWeeks(1) }.takeWhile { it in weeks }.count()
    val thisWeek = today.monday()
    val safe = thisWeek in weeks
    return Streak(
        current = endingIn(if (safe) thisWeek else thisWeek.minusWeeks(1)),
        longest = weeks.maxOfOrNull(::endingIn) ?: 0,
        safe = safe,
    )
}

/** The week with the most new streets, as its Monday and the metres; null if there never were any. */
fun bestWeek(rides: List<NewStreets>, zone: ZoneId): Pair<LocalDate, Double>? =
    metersByWeek(rides, zone).maxByOrNull { it.value }?.toPair()

/** The ride with the most new streets; null if there never were any. */
fun bestRide(rides: List<NewStreets>): NewStreets? = rides.filter { it.meters > 0 }.maxByOrNull { it.meters }

/** Only has weeks with a new street. A week starts on Monday, whatever the phone's language, and a ride belongs to the week it started in. */
private fun metersByWeek(rides: List<NewStreets>, zone: ZoneId): Map<LocalDate, Double> = rides.filter { it.meters > 0 }
    .groupBy({ Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate().monday() }, { it.meters })
    .mapValues { (_, meters) -> meters.sum() }

private fun LocalDate.monday() = with(previousOrSame(DayOfWeek.MONDAY))
