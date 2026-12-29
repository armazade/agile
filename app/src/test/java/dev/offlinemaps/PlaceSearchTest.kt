package dev.offlinemaps

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceSearchTest {
    private fun place(name: String, kind: String) = Place(name, kind, "Mitte", "10117", GeoPoint(52.5, 13.4))

    // They are translated by name, so a difference would only show up as a crash while searching.
    @Test fun `the app and the Rust library have the same categories`() {
        assertEquals(maps.core.Category.entries.map { it.name }, Category.entries.map { it.name })
    }

    @Test fun `a place without a name is called by its kind`() {
        assertEquals("Café Anna", place("Café Anna", "cafe").title)
        assertEquals("Drinking water", place("", "drinking_water").title)
        assertEquals("ATM", place("", "atm").title)
    }

    @Test fun `distance in metres`() {
        val alexanderplatz = GeoPoint(52.5219, 13.4132)
        val brandenburgGate = GeoPoint(52.5163, 13.3777)
        assertEquals(2480.0, alexanderplatz.metersTo(brandenburgGate), 25.0)
    }
}
