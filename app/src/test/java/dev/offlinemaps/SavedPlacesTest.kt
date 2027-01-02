package dev.offlinemaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedPlacesTest {
    private val anna = Place("Café Anna", "cafe", "Mitte", "10115", GeoPoint(52.53, 13.40), Category.COFFEE)

    private fun saved(name: String, group: Group = Group.FAVOURITES, place: Place = anna, north: Double = 0.0) =
        SavedPlace(name, name, group, place.copy(point = GeoPoint(place.point.lat + north, place.point.lon)))

    @Test fun `a saved place is found again under its own name and its old one`() {
        val mine = saved("Best coffee")
        val list = listOf(mine)
        assertEquals(mine, list.of(mine.shown))
        assertEquals(mine, list.of(anna))
        // From the map tiles: a little off, and without the details.
        assertEquals(mine, list.of(Place("Café Anna", "cafe", "", "", GeoPoint(52.5301, 13.4001))))
        assertNull(list.of(anna.copy(point = GeoPoint(52.54, 13.40))))
        assertNull(list.of(anna.copy(kind = "bus_stop")))
        assertNull(list.of(anna.copy(name = "Café Berta")))
    }

    @Test fun `a saved place is not listed a second time`() {
        val berta = anna.copy(name = "Café Berta")
        assertEquals(listOf(berta), listOf(anna, berta).without(listOf(saved("Best coffee"))))
    }

    @Test fun `home and work come first, then the closest`() {
        val list = listOf(saved("far", north = 0.2), saved("near", north = 0.1), saved("w", Group.Work, north = 0.5), saved("h", Group.Home, north = 0.9))
        assertEquals(listOf("h", "w", "near", "far"), list.closest(anna.point).map { it.name })
    }

    @Test fun `lists are sorted by name, after home, work and the favourites`() {
        val list = listOf(
            saved("z", Group.Named("parks")), saved("y", Group.Named("Cafés")), saved("x", Group.Named("Cafés")),
            saved("f"), saved("w", Group.Work), saved("h", Group.Home),
        )
        assertEquals(
            listOf(
                Group.Home to listOf("h"), Group.Work to listOf("w"), Group.FAVOURITES to listOf("f"),
                Group.Named("Cafés") to listOf("x", "y"), Group.Named("parks") to listOf("z"),
            ),
            list.grouped().map { (group, places) -> group to places.map { it.name } },
        )
    }

    @Test fun `typing the name of a list that exists means that list`() {
        val known = listOf("Home" to Group.Home, "Favourites" to Group.FAVOURITES, "Cafés" to Group.Named("Cafés"))
        assertEquals(Group.Home, groupNamed("home", known))
        assertEquals(Group.FAVOURITES, groupNamed(" favourites ", known))
        assertEquals(Group.Named("Cafés"), groupNamed("cafés", known))
        assertEquals(Group.Named("Parks"), groupNamed("Parks ", known))
    }

    @Test fun `a place is found by its name, its old name and its list`() {
        assertEquals("Best coffee Café Anna Cafés", saved("Best coffee", Group.Named("Cafés")).searchNames)
        assertEquals("x Café Anna Home Zuhause", saved("x", Group.Home).searchNames)
    }

    @Test fun `places without a name close to each other are different`() {
        val atm = Place("", "atm", "Mitte", "10115", GeoPoint(52.53, 13.40), Category.CASH)
        fun north(meters: Double) = atm.copy(point = GeoPoint(52.53 + meters / 111_200, 13.40))
        val mine = saved("My bank", place = atm)
        assertEquals(mine, listOf(mine).of(north(2.0)))
        assertNull(listOf(mine).of(north(30.0)))
    }

    @Test fun `of two saved places with the same name, the closest is meant`() {
        val (south, north) = saved("s") to saved("n", north = 0.0003)
        assertEquals(north, listOf(south, north).of(north.place))
    }
}
