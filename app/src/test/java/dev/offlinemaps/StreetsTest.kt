package dev.offlinemaps

import org.junit.Assert.assertEquals
import org.junit.Test

/** Known rides on a small made-up map: [x] metres east and [y] metres north of a corner. */
class StreetsTest {
    private fun at(x: Double, y: Double) = GeoPoint(52.5 + y / 111_200.0, 13.4 + x / (111_200.0 * Math.cos(Math.toRadians(52.5))))

    private fun piece(id: Int, way: Long, district: Int?, vararg points: Pair<Double, Double>): StreetPiece {
        val shape = points.map { (x, y) -> at(x, y) }
        return StreetPiece(id, way, Math.round(shape.meters() / 10).toInt(), shape.meters(), district, shape)
    }

    // A road of two pieces, a bike path beside the first of them, and a side street in another district.
    private val first = piece(1, 10, 1, 0.0 to 0.0, 200.0 to 0.0)
    private val second = piece(2, 10, 1, 200.0 to 0.0, 300.0 to 0.0)
    private val bikePath = piece(3, 11, null, 200.0 to 12.0, 0.0 to 12.0) // drawn the other way round
    private val sideStreet = piece(4, 12, 2, 200.0 to 0.0, 200.0 to 100.0, 300.0 to 100.0)

    private val streets = object : Streets {
        val all = listOf(first, second, bikePath, sideStreet)
        override val version = "test"
        override fun districts() = listOf(District(1, "South", 300.0), District(2, "North", 200.0))
        override fun ofWays(wayIds: Set<Long>) = all.filter { it.wayId in wayIds }
        override fun withIds(ids: Set<Int>) = all.filter { it.id in ids }
        override fun beside(side: StreetPiece) = if (side === bikePath) List(20) { Beside(it, 1, 19 - it) } else emptyList()
    }

    private fun ride(vararg matched: Pair<Long, List<Pair<Double, Double>>>) =
        streets.coverage(matched.map { (way, points) -> MatchedPiece(way, null, "road", 0.0, points.map { (x, y) -> at(x, y) }) })

    private fun score(vararg rides: Coverage) = streets.score(streets.ridden(rides.toList())).map { it.riddenMeters }

    private fun check(south: Double, north: Double, vararg rides: Coverage) {
        val (s, n) = score(*rides)
        assertEquals(south, s, 0.5)
        assertEquals(north, n, 0.5)
    }

    private val road = 10L
    private val path = 11L
    private val side = 12L

    @Test fun `without rides nothing is explored`() = check(0.0, 0.0)

    @Test fun `a ridden street counts for its district`() {
        check(300.0, 0.0, ride(road to listOf(0.0 to 0.0, 300.0 to 0.0)))
        check(0.0, 200.0, ride(side to listOf(200.0 to 0.0, 200.0 to 100.0, 300.0 to 100.0)))
    }

    @Test fun `the same street twice adds nothing`() {
        val ride = ride(road to listOf(0.0 to 0.0, 300.0 to 0.0))
        check(300.0, 0.0, ride, ride)
    }

    @Test fun `both directions count once`() {
        val there = road to listOf(0.0 to 0.0, 300.0 to 0.0)
        val back = road to listOf(300.0 to 0.0, 0.0 to 0.0)
        check(300.0, 0.0, ride(there, back))
        check(300.0, 0.0, ride(there), ride(back))
        check(300.0, 0.0, ride(back))
    }

    @Test fun `two rides can collect a street together`() {
        val west = ride(road to listOf(0.0 to 0.0, 50.0 to 0.0))
        val east = ride(road to listOf(200.0 to 0.0, 150.0 to 0.0))
        check(0.0, 0.0, west)
        check(0.0, 0.0, west, west)
        check(200.0, 0.0, west, east)
    }

    @Test fun `a street counts once half of it is ridden`() {
        check(0.0, 0.0, ride(road to listOf(0.0 to 0.0, 80.0 to 0.0)))
        check(200.0, 0.0, ride(road to listOf(0.0 to 0.0, 100.0 to 0.0)))
    }

    @Test fun `a bike path beside the road is the road`() {
        val onPath = ride(path to listOf(0.0 to 12.0, 200.0 to 12.0))
        check(200.0, 0.0, onPath)
        check(200.0, 0.0, onPath, ride(road to listOf(0.0 to 0.0, 200.0 to 0.0)))
        // Half on the road and half on the path.
        check(200.0, 0.0, ride(road to listOf(0.0 to 0.0, 100.0 to 0.0), path to listOf(100.0 to 12.0, 200.0 to 12.0)))
    }

    private fun gain(ride: Coverage, vararg before: Coverage) = streets.gain(before.toList(), ride).districts.map { Triple(it.name, it.before, it.after) }

    @Test fun `a ride gains only what the rides before it did not have`() {
        val all = ride(road to listOf(0.0 to 0.0, 300.0 to 0.0))
        val west = ride(road to listOf(0.0 to 0.0, 200.0 to 0.0))
        val north = ride(side to listOf(200.0 to 0.0, 200.0 to 100.0, 300.0 to 100.0))
        assertEquals(listOf("South"), gain(all).map { it.first })
        assertEquals(200.0, gain(all, west).single().second, 0.5)
        assertEquals(300.0, gain(all, west).single().third, 0.5)
        assertEquals(listOf("North"), gain(north, all).map { it.first })
        assertEquals(emptyList<Any>(), gain(west, all))
    }

    @Test fun `a ride that completes a started street gains all of it`() {
        val west = ride(road to listOf(0.0 to 0.0, 50.0 to 0.0))
        val east = ride(road to listOf(200.0 to 0.0, 150.0 to 0.0))
        assertEquals(emptyList<Any>(), gain(west))
        assertEquals(200.0, gain(east, west).single().third, 0.5)
    }

    @Test fun `each ride adds only what was new at the time`() {
        val west = ride(road to listOf(0.0 to 0.0, 50.0 to 0.0))
        val all = ride(road to listOf(0.0 to 0.0, 300.0 to 0.0))
        val north = ride(side to listOf(200.0 to 0.0, 200.0 to 100.0, 300.0 to 100.0))
        assertEquals(listOf(emptyList(), setOf(first, second), emptyList(), setOf(sideStreet)).map { it.toSet() },
            streets.newPieces(listOf(west, all, all, north)).map { it.toSet() })
    }

    @Test fun `a record needs a ride with new streets to beat`() {
        val short = ride(road to listOf(200.0 to 0.0, 300.0 to 0.0))
        val long = ride(side to listOf(200.0 to 0.0, 200.0 to 100.0, 300.0 to 100.0))
        assertEquals(false, streets.gain(emptyList(), short).record)
        assertEquals(true, streets.gain(listOf(short), long).record)
        assertEquals(false, streets.gain(listOf(long), short).record)
        assertEquals(false, streets.gain(listOf(short, long), long).record)
    }

    @Test fun `the lit streets are those that count, not the path beside them`() {
        val lit = streets.ridden(listOf(ride(path to listOf(0.0 to 12.0, 200.0 to 12.0))))
        assertEquals(listOf(first), lit)
    }

    @Test fun `crossing a street does not count for it`() =
        check(0.0, 0.0, ride(99L to listOf(100.0 to -50.0, 100.0 to 50.0), road to listOf(98.0 to 0.0, 102.0 to 0.0)))
}
