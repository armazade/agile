package dev.offlinemaps

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapScreenStateTest {
    private val cafe = Place("Café Anna", "cafe", "Mitte", "10115", GeoPoint(52.53, 13.40))
    private val a = GeoPoint(52.50, 13.30)
    private val b = GeoPoint(52.51, 13.45)
    private val here = GeoPoint(52.52, 13.41)
    private val found = RouteResult.Found(
        listOf(Route(listOf(here, a), 1200.0, 900.0), Route(listOf(here, b, a), 1500.0, 1000.0), Route(listOf(here, cafe.point, a), 1100.0, 1100.0)),
    )

    private fun routed(to: GeoPoint, state: MapScreenState = MapScreenState()) = state.apply {
        longPress(to)
        routeStarted(here)
        routeFinished(to, mode, BikeStyle.QUIET, found)
    }

    @Test fun `showing a place closes the search, drops the route and stops following`() {
        val s = routed(a)
        s.openSearch()
        s.follow()
        s.show(cafe)
        assertFalse(s.searching)
        assertFalse(s.following)
        assertNull(s.destination)
        assertNull(s.route)
        assertEquals(cafe.point, s.pin)
    }

    @Test fun `a long-press forgets the place and pins the destination`() {
        val s = MapScreenState().apply { show(cafe) }
        s.longPress(a)
        assertNull(s.place)
        assertEquals(a, s.pin)
        assertTrue(s.waiting)
    }

    @Test fun `a new destination never shows the old route`() {
        val s = routed(a)
        assertEquals(found.routes[0], s.route)
        s.longPress(b)
        assertNull(s.route)
        assertNull(s.start)
        assertTrue(s.waiting)
    }

    @Test fun `an answer for an earlier destination or mode is dropped`() {
        val s = routed(a)
        s.longPress(b)
        s.routeFinished(a, TravelMode.WALK, BikeStyle.QUIET, found)
        assertNull(s.result)
        s.changeMode(TravelMode.BIKE)
        s.routeFinished(b, TravelMode.WALK, BikeStyle.QUIET, found)
        assertNull(s.result)
        s.routeFinished(b, TravelMode.BIKE, BikeStyle.QUIET, RouteResult.NotFound)
        assertEquals(RouteResult.NotFound, s.result)
    }

    @Test fun `changing the mode asks again from the same start`() {
        val s = routed(a)
        s.changeMode(TravelMode.CAR)
        assertNull(s.result)
        assertEquals(here, s.start)
        assertEquals(a, s.destination)
    }

    @Test fun `a found route stops following, a failed one does not`() {
        val s = MapScreenState().apply { follow(); longPress(a) }
        s.routeFinished(a, s.mode, BikeStyle.QUIET, RouteResult.NotFound)
        assertTrue(s.following)
        s.changeMode(TravelMode.BIKE)
        s.routeFinished(a, s.mode, BikeStyle.QUIET, found)
        assertFalse(s.following)
    }

    @Test fun `closing the route returns to the place`() {
        val s = MapScreenState().apply { show(cafe); routeToPlace() }
        assertEquals(cafe.point, s.destination)
        s.closeRoute()
        assertNull(s.destination)
        assertEquals(cafe, s.place)
    }

    @Test fun `back leaves the search, then the route, then the place`() {
        val s = MapScreenState().apply { show(cafe); routeToPlace(); openSearch() }
        s.back()
        assertFalse(s.searching)
        assertEquals(cafe.point, s.destination)
        s.back()
        assertNull(s.destination)
        assertEquals(cafe, s.place)
        s.back()
        assertNull(s.place)
        assertFalse(s.canGoBack)
    }

    @Test fun `the rides open over everything else, and back returns to it`() {
        val s = routed(a).apply { openSearch(); openRides() }
        assertTrue(s.showingRides)
        assertFalse(s.searching)
        s.back()
        assertFalse(s.showingRides)
        assertEquals(a, s.destination)
    }

    @Test fun `the open rides survive saving`() {
        val saved = with(MapScreenState.Saver) { SaverScope { true }.save(MapScreenState().apply { openRides() }) }!!
        assertTrue(MapScreenState.Saver.restore(saved)!!.showingRides)
    }

    @Test fun `a ride opens over the list of rides, and back returns to the list`() {
        val s = MapScreenState().apply { openSearch(); openRide(5) }
        assertFalse(s.searching)
        assertEquals(5L, s.openRide)
        val restored = MapScreenState.Saver.restore(with(MapScreenState.Saver) { SaverScope { true }.save(s) }!!)!!
        assertEquals(5L, restored.openRide)
        s.back()
        assertNull(s.openRide)
        assertTrue(s.showingRides)
        s.openRide(5)
        s.closeRides()
        assertNull(s.openRide)
        assertFalse(s.canGoBack)
    }

    @Test fun `clear removes the place and the route`() {
        val s = MapScreenState().apply { show(cafe); routeToPlace() }
        s.clear()
        assertNull(s.pin)
        assertFalse(s.canGoBack)
    }

    @Test fun `routing to a place needs a place`() {
        val s = MapScreenState().apply { routeToPlace() }
        assertNull(s.destination)
    }

    @Test fun `saving keeps the choices and leaves the route to be worked out again`() {
        val s = routed(a).apply { show(cafe); routeToPlace(); changeMode(TravelMode.BIKE); openSearch(); follow() }
        s.routeFinished(cafe.point, TravelMode.BIKE, BikeStyle.QUIET, RouteResult.NotFound)
        val saved = with(MapScreenState.Saver) { SaverScope { true }.save(s) }!!
        val r = MapScreenState.Saver.restore(saved)!!
        assertTrue(r.searching)
        assertTrue(r.following)
        assertEquals(TravelMode.BIKE, r.mode)
        assertEquals(cafe, r.place)
        assertEquals(cafe.point, r.destination)
        assertNull(r.result)
        assertTrue(r.waiting)
    }

    @Test fun `an empty state survives saving`() {
        val saved = with(MapScreenState.Saver) { SaverScope { true }.save(MapScreenState()) }!!
        val r = MapScreenState.Saver.restore(saved)!!
        assertNull(r.pin)
        assertFalse(r.canGoBack)
    }

    private val cafes = CategoryOffer(Category.COFFEE, "Mitte")

    @Test fun `a category replaces the place and the route, and stays while its places are picked`() {
        val s = routed(a).apply { openSearch(); follow(); showCategory(cafes) }
        assertFalse(s.searching)
        assertFalse(s.following)
        assertNull(s.pin)
        s.tapped(cafe)
        assertEquals(cafe, s.place)
        s.show(cafe, cafes)
        assertEquals(cafes, s.category)
        s.back()
        assertNull(s.place)
        assertEquals(cafes, s.category)
        s.back()
        assertFalse(s.canGoBack)
    }

    @Test fun `a place found by name ends the category`() {
        val s = MapScreenState().apply { showCategory(cafes); show(cafe) }
        assertNull(s.category)
    }

    @Test fun `a tap on a place does not close a route`() {
        val s = routed(a).apply { tapped(cafe) }
        assertNull(s.place)
        assertEquals(found.routes[0], s.route)
    }

    @Test fun `the category survives saving`() {
        for (offer in listOf(cafes, CategoryOffer(Category.BIKE))) {
            val s = MapScreenState().apply { showCategory(offer); tapped(cafe.copy(category = Category.COFFEE)) }
            val restored = MapScreenState.Saver.restore(with(MapScreenState.Saver) { SaverScope { true }.save(s) }!!)!!
            assertEquals(offer, restored.category)
            assertEquals(s.place, restored.place)
        }
    }

    @Test fun `opening the rides closes the layer menu, which would stay on top of them`() {
        val s = MapScreenState().apply { openLayers() }
        s.openRides()
        assertFalse(s.choosingLayer)
        s.openLayers()
        s.openRide(1)
        assertFalse(s.choosingLayer)
    }

    private fun restored(s: MapScreenState) =
        MapScreenState.Saver.restore(with(MapScreenState.Saver) { SaverScope { true }.save(s) }!!)!!

    @Test fun `the saved places lie over the search, and back returns to it`() {
        val s = MapScreenState().apply { openSearch(); openSaved() }
        assertTrue(restored(s).showingSaved)
        s.back()
        assertFalse(s.showingSaved)
        assertTrue(s.searching)
        s.openSaved()
        s.show(cafe)
        assertFalse(s.showingSaved)
        assertFalse(s.searching)
        s.openSearch()
        s.openSaved()
        s.openRides()
        assertFalse(s.showingSaved)
    }

    @Test fun `a long-pressed point can be saved, and its route stays`() {
        val s = routed(a).apply { openSaving() }
        assertTrue(restored(s).saving)
        val from = s.toSave!!
        assertEquals(a, from.point)
        s.placeSaved(from, from.copy(name = "Bench"))
        assertFalse(s.saving)
        assertEquals("Bench", s.place?.name)
        assertEquals(found.routes[0], s.route)
        s.closeRoute()
        assertEquals("Bench", s.place?.name)
    }

    @Test fun `a renamed place is shown with its new name, unless the user has moved on`() {
        val s = MapScreenState().apply { show(cafe); openSaving() }
        s.placeSaved(cafe, cafe.copy(name = "Anna"))
        assertEquals("Anna", s.place?.name)
        s.longPress(b)
        s.placeSaved(cafe, cafe.copy(name = "Late"))
        assertNull(s.place)
    }

    @Test fun `saving needs something to save, and ends when the rides open`() {
        val s = MapScreenState().apply { openSaving() }
        assertFalse(s.saving)
        s.show(cafe)
        s.openSaving()
        s.openRides()
        assertFalse(s.saving)
    }

    @Test fun `the suggested route is shown until another is chosen`() {
        val s = routed(a)
        assertEquals(found.routes, s.routes)
        assertEquals(found.routes[0], s.route)
        s.choose(2)
        assertEquals(found.routes[2], s.route)
        s.choose(3)
        assertEquals(found.routes[2], s.route)
    }

    @Test fun `new routes start with the suggested one`() {
        for (change in listOf<MapScreenState.() -> Unit>(
            { longPress(b) }, { changeMode(TravelMode.BIKE) }, { closeRoute(); longPress(a) }, { changeMode(TravelMode.BIKE); changeBikeStyle(BikeStyle.FAST) },
        )) {
            val s = routed(a).apply { choose(1); change() }
            assertTrue(s.waiting)
            s.routeFinished(s.destination!!, s.mode, s.bikeStyle, found)
            assertEquals(found.routes[0], s.route)
        }
    }

    @Test fun `quiet or fast asks again for a bike only, and a late answer is dropped`() {
        val s = routed(a).apply { changeBikeStyle(BikeStyle.FAST) }
        assertEquals(found.routes[0], s.route)
        s.changeMode(TravelMode.BIKE)
        s.routeFinished(a, TravelMode.BIKE, BikeStyle.QUIET, found)
        assertTrue(s.waiting)
        s.routeFinished(a, TravelMode.BIKE, BikeStyle.FAST, found)
        assertEquals(here, s.start)
        s.changeBikeStyle(BikeStyle.QUIET)
        assertTrue(s.waiting)
    }

    @Test fun `the bike style survives saving, but the routes start with the suggested one, as they may be others`() {
        val s = restored(routed(a).apply { changeBikeStyle(BikeStyle.FAST); choose(2) })
        assertEquals(BikeStyle.FAST, s.bikeStyle)
        assertTrue(s.waiting)
        s.routeFinished(a, s.mode, s.bikeStyle, found)
        assertEquals(found.routes[0], s.route)
    }
}
