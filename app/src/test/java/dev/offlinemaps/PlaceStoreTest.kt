package dev.offlinemaps

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.xml.sax.SAXException

class PlaceStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "places.gpx") }
    private val store by lazy { PlaceStore(file) }

    private val cafe = SavedPlace(
        "1", "Best \"coffee\" & <cake> ☕", Group.Named("Cafés & more"),
        Place("Café Anna", "cafe", "Mitte", "10115", GeoPoint(52.530000000000123, 13.4), Category.COFFEE),
    )
    private val home = SavedPlace("2", "Home sweet home", Group.Home, Place("Torstraße 12", "address", "Mitte", "10119", GeoPoint(52.52, 13.41)))
    private val bench = SavedPlace("3", "Bench", Group.FAVOURITES, Place("Bench", "", "", "", GeoPoint(-0.00001, 0.00002)))

    private val PlaceStore.now get() = places.value.list
    private fun PlaceStore.export() = ByteArrayOutputStream().also(::exportGpx).toByteArray()
    private fun other() = PlaceStore(File(folder.root, "other/places.gpx"))

    private fun saveAll(to: PlaceStore = store) = listOf(cafe, home, bench).forEach(to::save)

    @Test fun `without a file there are no places`() {
        assertNull(store.places.value)
        store.load()
        assertEquals(SavedPlaces.Found(emptyList()), store.places.value)
    }

    @Test fun `places come back exactly the same after a restart, without any map data`() {
        saveAll()
        val restarted = PlaceStore(file).apply { load() }
        assertEquals(listOf(cafe, home, bench), restarted.now)
        assertEquals(listOf("places.gpx"), folder.root.list()!!.toList())
    }

    @Test fun `saving again changes the place, deleting removes only that one`() {
        saveAll()
        store.save(cafe.copy(name = "Anna", group = Group.Work))
        store.delete(home.id)
        assertEquals(listOf(cafe.copy(name = "Anna", group = Group.Work), bench), PlaceStore(file).apply { load() }.now)
    }

    @Test fun `a new home moves the old one to the favourites`() {
        saveAll()
        store.save(bench.copy(group = Group.Home))
        assertEquals(listOf(Group.Named("Cafés & more"), Group.FAVOURITES, Group.Home), store.now.map { it.group })
        store.save(bench.copy(group = Group.Home, name = "New"))
        assertEquals("New", store.now.single { it.group == Group.Home }.name)
    }

    @Test fun `text that XML cannot hold does not make the file unreadable`() {
        val saved = store.save(cafe.copy(name = " a\u0000b\n\u0007c\uD800\uFFFF\t", group = Group.Named("x\u0001y\r")))
        assertEquals("a b  c", saved.name)
        assertEquals(Group.Named("x y"), saved.group)
        assertEquals(listOf(saved), PlaceStore(file).apply { load() }.now)
    }

    @Test fun `a file that cannot be read is an error and is never overwritten`() {
        saveAll()
        val whole = file.readText()
        for (damaged in listOf("", whole.dropLast(20), "<html/>", whole.replace("lat=\"52.52\"", "lat=\"x\""))) {
            file.writeText(damaged)
            val restarted = PlaceStore(file).apply { load() }
            assertTrue(restarted.places.value is SavedPlaces.Failed)
            assertThrows(IOException::class.java) { restarted.save(cafe) }
            assertThrows(IOException::class.java) { restarted.delete(cafe.id) }
            assertThrows(IOException::class.java) { restarted.importGpx(whole.byteInputStream()) }
            assertThrows(IOException::class.java) { restarted.export() }
            assertEquals(damaged, file.readText())
        }
        file.writeText(whole)
        assertEquals(3, PlaceStore(file).apply { load() }.now.size)
    }

    @Test fun `when writing fails, the file and the list stay as they were`() {
        saveAll()
        val before = file.readText()
        File(file.path + ".tmp").mkdir() // so that it cannot be written
        assertThrows(IOException::class.java) { store.save(cafe.copy(name = "Anna")) }
        assertThrows(IOException::class.java) { store.delete(cafe.id) }
        assertEquals(before, file.readText())
        assertEquals(listOf(cafe, home, bench), store.now)
    }

    @Test fun `half a file left by a killed app is ignored`() {
        saveAll()
        File(file.path + ".tmp").writeText("<gpx><wpt")
        assertEquals(3, PlaceStore(file).apply { load() }.now.size)
    }

    @Test fun `exported places come back exactly the same, and only once`() {
        saveAll()
        val gpx = store.export()
        val other = other()
        assertEquals(PlacesImported(3, 0), other.importGpx(gpx.inputStream()))
        assertEquals(store.now, other.now)
        assertEquals(PlacesImported(0, 3), other.importGpx(gpx.inputStream()))
        assertEquals(store.now, other.now)
    }

    @Test fun `importing keeps what the phone has`() {
        saveAll()
        val gpx = store.export()
        val mine = other()
        val edited = cafe.copy(name = "Anna")
        val myHome = SavedPlace("9", "Flat", Group.Home, cafe.place)
        val sameBench = bench.copy(id = "8", group = Group.Named("Parks"))
        listOf(edited, myHome, sameBench).forEach(mine::save)
        assertEquals(PlacesImported(1, 2), mine.importGpx(gpx.inputStream()))
        assertEquals(listOf(edited, myHome, sameBench, home.copy(group = Group.FAVOURITES)), mine.now)
    }

    @Test fun `a damaged file adds nothing`() {
        saveAll()
        val gpx = String(store.export())
        val other = other().apply { save(bench) }
        for (damaged in listOf(gpx.take(gpx.lastIndexOf("<wpt")), "not xml", "<html/>")) {
            assertThrows(SAXException::class.java) { other.importGpx(damaged.byteInputStream()) }
            assertEquals(listOf(bench), other.now)
        }
    }

    @Test fun `waypoints from another app are favourites`() {
        val gpx = """<gpx version="1.1" creator="x" xmlns="http://www.topografix.com/GPX/1/1"><metadata><name>File</name></metadata>
            <wpt lat="52.5" lon="13.4"><ele>34</ele><name> Lake
            </name><type>Water</type></wpt><wpt lat="52.6" lon="13.5"/><trk><name>Ride</name></trk></gpx>"""
        assertEquals(PlacesImported(2, 0), store.importGpx(gpx.byteInputStream()))
        assertEquals(listOf("Lake", "52.60000, 13.50000"), store.now.map { it.name })
        assertEquals(listOf(Group.FAVOURITES, Group.FAVOURITES), store.now.map { it.group })
        assertEquals("Lake", store.now.first().place.name)
        assertNotEquals(store.now[0].id, store.now[1].id)
        assertEquals(PlacesImported(0, 2), store.importGpx(gpx.byteInputStream()))
    }
}
