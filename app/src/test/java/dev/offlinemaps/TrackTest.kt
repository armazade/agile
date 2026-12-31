package dev.offlinemaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackTest {
    /** [meters] north of a fixed point, [second] seconds into the ride. */
    private fun fix(second: Int, meters: Double, accuracy: Float = 4f) =
        Fix(second * 1000L, GeoPoint(52.5 + meters / 111_200.0, 13.4), accuracy, 4.5f, screenOn = false)

    @Test fun `a reading survives being written and read`() {
        val fix = fix(3, 12.5)
        assertEquals(fix, Fix.parse(fix.toLine()))
    }

    @Test fun `a line cut off by a killed app is skipped`() {
        val line = fix(3, 12.5).toLine()
        for (end in 0 until line.length) assertNull("'${line.take(end)}'", Fix.parse(line.take(end)))
    }

    @Test fun `a ride without gaps is one part`() {
        val track = trackOf((0..100).map { fix(it, it * 6.0) })
        assertEquals(1, track.parts.size)
        assertEquals(600.0, track.meters, 1.0)
        assertEquals(emptyList<Gap>(), track.gaps)
    }

    @Test fun `missing readings split the ride instead of being filled in`() {
        val track = trackOf((0..50).map { fix(it, it * 6.0) } + (130..180).map { fix(it, it * 6.0) })
        assertEquals(2, track.parts.size)
        assertEquals(600.0, track.meters, 1.0)
        assertEquals(480.0, track.gaps.single().meters, 1.0)
        assertEquals(80.0, track.gaps.single().seconds, 0.0)
    }

    @Test fun `waiting at a red light adds no distance and no gap`() {
        val ride = (0..10).map { fix(it, it * 6.0) } + (11..200).map { fix(it, 60.0 + it % 3) } + (201..210).map { fix(it, 60.0 + (it - 200) * 6.0) }
        val track = trackOf(ride)
        assertEquals(1, track.parts.size)
        assertEquals(120.0, track.meters, 6.0)
    }

    @Test fun `inaccurate readings are left out`() {
        val track = trackOf(listOf(fix(0, 0.0), fix(1, 6.0), fix(2, 80.0, accuracy = 60f), fix(3, 18.0)))
        assertEquals(18.0, track.meters, 0.1)
    }

    @Test fun `an empty ride has no parts`() {
        assertEquals(Track(emptyList(), emptyList()), trackOf(emptyList()))
    }

    @Test fun `pieces of one street are listed once`() {
        fun piece(name: String?, use: String = "road") = MatchedPiece(1, name, use, 50.0, listOf(GeoPoint(52.5, 13.4), GeoPoint(52.6, 13.4)))
        val stretches = listOf(piece("Torstraße"), piece("Torstraße"), piece(null, "cycleway"), piece("Torstraße")).stretches()
        assertEquals(listOf("Torstraße" to 100.0, "cycleway, no name" to 50.0, "Torstraße" to 50.0), stretches.map { it.label to it.meters })
    }
}
