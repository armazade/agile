package dev.offlinemaps

import org.junit.Assert.assertEquals
import org.junit.Test

class RouteTest {
    private fun route(meters: Double, minutes: Double) = Route(emptyList(), meters, minutes * 60)

    @Test fun `slower and shorter, faster and longer`() {
        val suggested = route(6100.0, 25.0)
        assertEquals(RouteDifference(4, -1200), route(4900.0, 29.0).comparedTo(suggested))
        assertEquals(RouteDifference(-2, 300), route(6400.0, 23.0).comparedTo(suggested))
        assertEquals(RouteDifference(0, 0), suggested.comparedTo(suggested))
    }

    @Test fun `the difference fits the rounded totals on the screen`() {
        // Shown as 25 and 26 min, 6.1 and 6.2 km, though they are only 12 s and 20 m apart.
        assertEquals(RouteDifference(1, 100), route(6160.0, 25.6).comparedTo(route(6140.0, 25.4)))
        // Shown as 990 m and 1.1 km.
        assertEquals(RouteDifference(0, 110), route(1080.0, 12.0).comparedTo(route(991.0, 12.0)))
        // Never shown as 0 min.
        assertEquals(RouteDifference(0, 10), route(30.0, 0.3).comparedTo(route(20.0, 0.1)))
    }
}
