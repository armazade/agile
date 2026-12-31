package dev.offlinemaps

/** A piece of one street that was ridden. [name] is null for most bike paths; [use] is for example "road" or "cycleway". */
data class MatchedPiece(val wayId: Long, val name: String?, val use: String, val meters: Double, val points: List<GeoPoint>)

sealed interface MatchResult {
    /** [missingMeters] were ridden, but no street was found for them. */
    data class Matched(val pieces: List<MatchedPiece>, val missingMeters: Double, val millis: Long) : MatchResult
    data class Failed(val reason: String) : MatchResult
}

/** Finds the streets under a recorded ride. Screens use only this, so the engine can be replaced. */
interface TrackMatcher {
    /** Safe to call from the main thread. */
    suspend fun match(track: Track): MatchResult
}

/** Consecutive pieces of the same street, or of the same kind of nameless path. */
data class Stretch(val label: String, val pieces: List<MatchedPiece>) {
    val meters = pieces.sumOf { it.meters }
    val middle = pieces[pieces.size / 2].points.let { it[it.size / 2] }
}

fun List<MatchedPiece>.stretches(): List<Stretch> {
    val groups = mutableListOf<MutableList<MatchedPiece>>()
    fun MatchedPiece.label() = name ?: "$use, no name"
    for (piece in this) {
        val current = groups.lastOrNull()
        if (current != null && current.last().label() == piece.label()) current += piece else groups += mutableListOf(piece)
    }
    return groups.map { Stretch(it.first().label(), it) }
}
