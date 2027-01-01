package dev.offlinemaps

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameTest {
    private val zone = ZoneId.of("Europe/Berlin")

    private fun ride(day: String, meters: Double = 100.0, time: String = "12:00") =
        NewStreets(LocalDateTime.parse("${day}T$time").atZone(zone).toInstant().toEpochMilli(), meters)

    private fun streak(today: String, vararg rides: NewStreets) = streakOf(rides.toList(), LocalDate.parse(today), zone)

    @Test fun `badges come at 25, 50, 75 and 100 percent`() {
        val expected = mapOf(0.0 to null, 2_400.0 to null, 2_500.0 to 25, 4_900.0 to 25, 5_000.0 to 50, 7_500.0 to 75, 9_990.0 to 75, 10_000.0 to 100)
        assertEquals(expected, expected.mapValues { (ridden, _) -> badgeFor(ridden, 10_000.0)?.percent })
        assertNull(badgeFor(0.0, 0.0))
    }

    @Test fun `all of a district is enough although the sum is not exact`() =
        assertEquals(Badge.ALL, badgeFor(List(10) { 0.1 }.sum() * 10_000, 10_000.0))

    @Test fun `a ride earns a badge only when it passes one`() {
        fun badge(before: Double, after: Double) = DistrictGain("Mitte", 10_000.0, before, after).newBadge
        assertNull(badge(0.0, 2_000.0))
        assertEquals(Badge.QUARTER, badge(2_000.0, 3_000.0))
        assertNull(badge(3_000.0, 4_000.0))
        assertEquals(Badge.THREE_QUARTERS, badge(2_000.0, 8_000.0))
    }

    @Test fun `the next badge is the closest one in a district that was visited`() {
        val untouched = DistrictScore("Tiny", 100.0, 0.0)
        val complete = DistrictScore("Done", 1_000.0, 1_000.0)
        val far = DistrictScore("Far", 50_000.0, 1_000.0)
        val close = DistrictScore("Close", 10_000.0, 4_000.0)
        val next = nextBadge(listOf(untouched, complete, far, close))!!
        assertEquals("Close" to Badge.HALF, next.district to next.badge)
        assertEquals(1_000.0, next.metersToGo, 1.0)
        assertNull(nextBadge(listOf(untouched, complete)))
    }

    // 2027-01-04 is a Monday.

    @Test fun `without new streets there is no streak`() {
        assertEquals(Streak(0, 0, false), streak("2027-01-06"))
        assertEquals(Streak(0, 0, false), streak("2027-01-06", ride("2027-01-05", meters = 0.0)))
    }

    @Test fun `weeks in a row count, also over new year`() =
        assertEquals(Streak(3, 3, true), streak("2027-01-06", ride("2026-12-22"), ride("2026-12-31"), ride("2027-01-04"), ride("2027-01-05")))

    @Test fun `a streak lasts until a whole week was missed`() {
        val rides = arrayOf(ride("2026-12-22"), ride("2026-12-31"))
        assertEquals(Streak(2, 2, false), streak("2027-01-10", *rides))
        assertEquals(Streak(0, 2, false), streak("2027-01-11", *rides))
    }

    @Test fun `a ride without new streets does not keep a streak`() =
        assertEquals(Streak(1, 1, true), streak("2027-01-13", ride("2026-12-31"), ride("2027-01-05", meters = 0.0), ride("2027-01-12")))

    @Test fun `a week ends on Sunday at midnight where the rider is`() {
        assertEquals(Streak(1, 1, true), streak("2027-01-04", ride("2027-01-04", time = "00:10")))
        assertEquals(Streak(1, 1, false), streak("2027-01-04", ride("2027-01-03", time = "23:50")))
    }

    @Test fun `the best week adds up its rides`() {
        val rides = listOf(ride("2026-12-29", 500.0), ride("2027-01-04", 300.0), ride("2027-01-10", 300.0))
        assertEquals(LocalDate.parse("2027-01-04") to 600.0, bestWeek(rides, zone))
        assertEquals(500.0, bestRide(rides)!!.meters, 0.0)
        assertNull(bestWeek(listOf(ride("2027-01-04", 0.0)), zone))
        assertNull(bestRide(listOf(ride("2027-01-04", 0.0))))
    }
}
