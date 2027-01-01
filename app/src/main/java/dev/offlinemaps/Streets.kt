package dev.offlinemaps

import java.util.BitSet
import kotlin.math.cos
import kotlin.math.hypot

/**
 * A street between two junctions, divided into [slots] of equal length. [district] is null for one
 * that does not count itself, such as a bike path beside a road: riding it counts for the road.
 */
class StreetPiece(val id: Int, val wayId: Long, val slots: Int, val meters: Double, val district: Int?, val shape: List<GeoPoint>)

/** Riding [sideSlot] of a piece that does not count itself counts as riding [slot] of [piece]. */
data class Beside(val sideSlot: Int, val piece: Int, val slot: Int)

/** [meters] is the length of all its streets. */
data class District(val id: Int, val name: String, val meters: Double)

/** All streets that can be explored. These functions read a file, so keep them off the main thread. */
interface Streets {
    /** Changes with the map data. The ids of pieces mean nothing in another version. */
    val version: String
    fun districts(): List<District>
    fun ofWays(wayIds: Set<Long>): List<StreetPiece>
    fun withIds(ids: Set<Int>): List<StreetPiece>
    fun beside(side: StreetPiece): List<Beside>
}

/** The slots that were ridden, by piece. Only has pieces that count. */
typealias Coverage = Map<Int, BitSet>

data class DistrictScore(val name: String, val meters: Double, val riddenMeters: Double)

/** A district where a ride added something: [before] and [after] are the ridden metres of its [meters]. */
data class DistrictGain(val name: String, val meters: Double, val before: Double, val after: Double)

/** What the matched pieces of one ride cover. Direction does not matter. */
fun Streets.coverage(matched: List<MatchedPiece>): Coverage {
    val lines = matched.groupBy({ it.wayId }, { it.points })
    val covered = HashMap<Int, BitSet>()
    fun cover(piece: Int, slot: Int) = covered.getOrPut(piece) { BitSet() }.set(slot)
    for (piece in ofWays(lines.keys)) {
        val middles = piece.shape.slotMiddles(piece.slots)
        val ridden = middles.indices.filter { slot -> lines.getValue(piece.wayId).any { middles[slot].isOn(it) } }
        if (ridden.isEmpty()) continue
        if (piece.district != null) {
            for (slot in ridden) cover(piece.id, slot)
        } else {
            for (beside in beside(piece)) if (beside.sideSlot in ridden) cover(beside.piece, beside.slot)
        }
    }
    return covered
}

/** The pieces that count as ridden after all [rides] together. Two rides may share a piece between them. */
fun Streets.ridden(rides: List<Coverage>): List<StreetPiece> {
    val covered = HashMap<Int, BitSet>()
    for (ride in rides) for ((piece, slots) in ride) covered.getOrPut(piece) { BitSet() }.or(slots)
    return withIds(covered.keys).filter { covered.getValue(it.id).cardinality() >= RIDDEN_SHARE * it.slots }
}

/** The score of every district, also of those without a [ridden] piece. */
fun Streets.score(ridden: List<StreetPiece>): List<DistrictScore> {
    val meters = ridden.groupBy { it.district }.mapValues { (_, pieces) -> pieces.sumOf { it.meters } }
    return districts().map { DistrictScore(it.name, it.meters, meters[it.id] ?: 0.0) }
}

/** What [ride] added to the rides [before] it. Only has the districts that went up. */
fun Streets.gain(before: List<Coverage>, ride: Coverage): List<DistrictGain> =
    score(ridden(before)).zip(score(ridden(before + ride))) { old, new -> DistrictGain(new.name, new.meters, old.riddenMeters, new.riddenMeters) }
        .filter { it.after > it.before }

private fun List<GeoPoint>.slotMiddles(slots: Int): List<GeoPoint> {
    val slotMeters = meters() / slots
    var segment = 0
    var before = 0.0 // length up to the start of the segment
    return List(slots) { slot ->
        val along = (slot + 0.5) * slotMeters
        while (segment < size - 2 && before + this[segment].metersTo(this[segment + 1]) < along) {
            before += this[segment].metersTo(this[segment + 1])
            segment++
        }
        val (from, to) = this[segment] to this[segment + 1]
        val part = ((along - before) / from.metersTo(to)).coerceIn(0.0, 1.0)
        GeoPoint(from.lat + part * (to.lat - from.lat), from.lon + part * (to.lon - from.lon))
    }
}

private fun GeoPoint.isOn(line: List<GeoPoint>) = line.zipWithNext().any { (a, b) -> metersToSegment(a, b) <= SAME_LINE_M }

private fun GeoPoint.metersToSegment(a: GeoPoint, b: GeoPoint): Double {
    // Scaled so that a degree is equally long in both directions.
    val scale = cos(Math.toRadians(lat))
    val (north, east) = b.lat - a.lat to (b.lon - a.lon) * scale
    val length = hypot(north, east)
    val part = if (length == 0.0) 0.0 else ((lat - a.lat) * north + (lon - a.lon) * scale * east) / (length * length)
    val t = part.coerceIn(0.0, 1.0)
    return metersTo(GeoPoint(a.lat + t * (b.lat - a.lat), a.lon + t * (b.lon - a.lon)))
}

/** Of its slots. Riding along a street should collect it, without having to ride all of it exactly. */
private const val RIDDEN_SHARE = 0.5

/** The matcher's line and ours come from the same map, so they differ only by rounding. */
private const val SAME_LINE_M = 3.0
