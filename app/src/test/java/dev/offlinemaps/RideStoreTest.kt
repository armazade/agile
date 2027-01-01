package dev.offlinemaps

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.BitSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RideStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val dir by lazy { File(folder.root, "rides") }
    private val store by lazy { RideStore(dir) }

    private val start = 1_800_000_000_123

    private fun fix(second: Int) =
        Fix(start + second * 1000L, GeoPoint(52.5 + second * 6.0 / 111_200.0, 13.400000000000123), 4.25f, 4.5f, second % 2 == 0)

    private fun RideStore.record(startMs: Long, fixes: List<Fix>) =
        writer(begin(startMs)).use { out -> fixes.forEach { out.write(it.toLine() + "\n") } }

    private fun RideStore.export() = ByteArrayOutputStream().also(::exportGpx).toByteArray()
    private fun RideStore.import(gpx: String) = importGpx(gpx.byteInputStream())

    @Test fun `a store without rides is empty`() {
        assertEquals(emptyList<Ride>(), store.finished())
        assertNull(store.unfinished())
        store.finish()
    }

    @Test fun `a ride is listed once it is finished`() {
        store.record(start, listOf(fix(0), fix(1)))
        assertEquals(emptyList<Ride>(), store.finished())
        assertEquals(start, store.unfinished()?.startMs)
        store.finish()
        assertNull(store.unfinished())
        assertEquals(listOf(fix(0), fix(1)), store.read(store.finished().single()))
    }

    @Test fun `a ride cut short goes on in the same file, without the incomplete line`() {
        store.record(start, listOf(fix(0), fix(1)))
        val file = store.unfinished()!!.file
        file.appendText(fix(2).toLine().dropLast(8)) // the app was killed while writing
        store.record(start + 60_000, listOf(fix(60), fix(61)))
        store.finish()
        assertEquals(listOf(fix(0), fix(1), fix(60), fix(61)), store.read(store.finished().single()))
    }

    @Test fun `the summary is remembered in a file, and goes with the ride`() {
        store.record(start, List(5, ::fix))
        store.finish()
        val ride = store.finished().single()
        val summary = store.summary(ride)
        assertEquals(24.0, summary.meters, 0.1)
        assertEquals(4.0, summary.seconds, 0.0)
        assertEquals(summary, RideStore(dir).summary(ride))
        val file = File(dir, "$start.summary")
        file.writeText("$TRACK_RULES,7.0,8.0")
        assertEquals(RideSummary(7.0, 8.0), RideStore(dir).summary(ride))
        for (useless in listOf("", "0,7.0,8.0", "$TRACK_RULES,7.0", "$TRACK_RULES,x,8.0")) {
            file.writeText(useless)
            assertEquals(summary, RideStore(dir).summary(ride))
        }
        store.delete(ride)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test fun `the longest ride is found, also among the older ones only`() {
        assertNull(store.longest())
        for ((day, seconds) in listOf(5, 20, 10).withIndex()) {
            store.record(start + day * 86_400_000L, List(seconds, ::fix))
            store.finish()
        }
        assertEquals(start + 86_400_000L, store.longest()?.ride?.startMs)
        assertEquals(start, store.longest(beforeMs = start + 86_400_000L)?.ride?.startMs)
        assertNull(store.longest(beforeMs = start))
    }

    @Test fun `a ride without readings is dropped`() {
        store.record(start, emptyList())
        store.finish()
        assertNull(store.unfinished())
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())
    }

    @Test fun `the newest ride comes first`() {
        for (s in listOf(5L, 20L, 10L)) {
            store.record(s, listOf(fix(0)))
            store.finish()
        }
        assertEquals(listOf(20L, 10L, 5L), store.finished().map { it.startMs })
    }

    @Test fun `the summary has the distance and the time`() {
        store.record(start, (0..100).map(::fix))
        store.finish()
        val summary = store.summary(store.finished().single())
        assertEquals(600.0, summary.meters, 1.0)
        assertEquals(100.0, summary.seconds, 0.0)
    }

    @Test fun `what a ride covers is remembered for one version of the map only`() {
        store.record(start, listOf(fix(0)))
        store.finish()
        val ride = store.finished().single()
        assertNull(store.coverage(ride, "a"))
        for (coverage in listOf(emptyMap(), mapOf(7 to bits(0, 3, 200), 9 to bits(1)))) {
            store.saveCoverage(ride, "a", coverage)
            assertEquals(coverage, store.coverage(ride, "a"))
            assertNull(store.coverage(ride, "b"))
        }
        store.delete(ride)
        assertEquals(0, dir.list()!!.size)
        // Matching may end after the ride was deleted.
        store.saveCoverage(ride, "a", mapOf(7 to bits(1)))
        assertEquals(0, dir.list()!!.size)
    }

    private fun bits(vararg slots: Int) = BitSet().apply { slots.forEach(::set) }

    @Test fun `deleting a ride leaves nothing of it and keeps the others`() {
        for (s in listOf(5L, 10L)) {
            store.record(s, listOf(fix(0)))
            store.finish()
        }
        val ride = store.finished().first()
        store.report(ride).writeText("report")
        store.delete(ride)
        assertEquals(listOf("5.csv"), dir.list()!!.toList())
    }

    @Test fun `exported rides come back exactly the same`() {
        store.record(start, (0..50).map(::fix))
        store.finish()
        store.record(start + 100_000, (200..210).map(::fix))
        store.finish()
        val gpx = store.export()

        val other = RideStore(File(folder.root, "other"))
        assertEquals(ImportResult(2, 0, 0, null), other.importGpx(gpx.inputStream()))
        assertEquals(store.finished().map { it.startMs to it.file.readText() }, other.finished().map { it.startMs to it.file.readText() })
        assertEquals(ImportResult(0, 2, 0, null), other.importGpx(gpx.inputStream()))
    }

    @Test fun `the ride being recorded is not exported`() {
        store.record(start, listOf(fix(0)))
        assertEquals(0, store.exportGpx(ByteArrayOutputStream()))
        assertEquals(ImportResult(0, 0, 0, null), store.importGpx(store.export().inputStream()))
    }

    @Test fun `coordinates near zero are written without an exponent`() {
        store.record(start, listOf(fix(0).copy(point = GeoPoint(0.00001, -0.00002))))
        store.finish()
        assertTrue("lat=\"0.000010\" lon=\"-0.000020\"" in String(store.export()))
    }

    @Test fun `a track from another app is a ride`() {
        val result = store.import(
            """<?xml version="1.0"?>
            <gpx version="1.1" creator="x" xmlns="http://www.topografix.com/GPX/1/1">
              <metadata><time>2020-01-01T00:00:00Z</time></metadata>
              <trk><name>Ride</name>
                <trkseg><trkpt lat="52.5" lon="13.4"><ele>34</ele><time>2026-05-01T12:00:00+02:00</time></trkpt></trkseg>
                <trkseg><trkpt lat="52.6" lon="13.5"><time>2026-05-01T10:00:05.500Z</time></trkpt>
                  <trkpt lat="52.7" lon="13.5"/></trkseg>
              </trk>
              <trk><trkseg><trkpt lat="52.5" lon="13.4"/></trkseg></trk>
            </gpx>""",
        )
        assertEquals(ImportResult(1, 0, 1, null), result)
        val ride = store.finished().single()
        assertEquals(1_777_629_600_000, ride.startMs)
        assertEquals(
            listOf(
                Fix(1_777_629_600_000, GeoPoint(52.5, 13.4), 0f, 0f, false),
                Fix(1_777_629_605_500, GeoPoint(52.6, 13.5), 0f, 0f, false),
            ),
            store.read(ride),
        )
    }

    @Test fun `a file that breaks off keeps the complete rides before it`() {
        store.record(start, listOf(fix(0)))
        store.finish()
        store.record(start + 9000, listOf(fix(9)))
        store.finish()
        val gpx = String(store.export())
        val other = RideStore(File(folder.root, "other"))
        val result = other.import(gpx.take(gpx.lastIndexOf("</trkseg>")))
        assertEquals(1, result.added)
        assertNotNull(result.error)
        assertEquals(1, other.finished().size)
        assertFalse(File(folder.root, "other").list()!!.any { it.endsWith("tmp") })
    }

    @Test fun `something that is not GPX is an error`() {
        assertNotNull(store.import("not xml").error)
        assertEquals(ImportResult(0, 0, 0, null), store.import("<html/>"))
    }
}
