package dev.offlinemaps

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap
import org.xml.sax.SAXException

/** A recorded ride. [startMs] is when it was started and also identifies it. */
data class Ride(val startMs: Long, val file: File)

data class RideSummary(val meters: Double, val seconds: Double)

data class RideLength(val ride: Ride, val meters: Double)

/** [known] rides were already here and [untimed] tracks had no times. After an [error], what was added before it is kept. */
data class ImportResult(val added: Int, val known: Int, val untimed: Int, val error: String?)

/**
 * The rides in [dir], one file each with a line per GPS reading. While a ride is being recorded
 * its file has another ending, so a ride cut short by a killed app or an empty battery can be
 * found again. Everything here reads or writes files, so keep it off the main thread.
 */
class RideStore(private val dir: File) {
    private val summaries = ConcurrentHashMap<Long, RideSummary>()

    /** The newest first. */
    fun finished(): List<Ride> = rides(FINISHED).filter { it.file.length() > 0 }.sortedByDescending { it.startMs }

    /** The ride being recorded, or one that was cut short. */
    fun unfinished(): Ride? = rides(UNFINISHED).maxByOrNull { it.startMs }

    /** The unfinished ride if there is one, or else a new one. */
    fun begin(nowMs: Long): Ride = unfinished() ?: Ride(nowMs, file(nowMs, UNFINISHED))

    /** Adds to what [ride] already has. */
    fun writer(ride: Ride): Writer {
        dir.mkdirs()
        val cutOff = ride.file.length() > 0
        // The last line may be incomplete. An empty line is skipped when reading.
        return FileOutputStream(ride.file, true).writer().apply { if (cutOff) write("\n") }
    }

    /** Ends the unfinished ride. One without any reading is dropped. */
    fun finish() {
        for (ride in rides(UNFINISHED)) {
            if (ride.file.length() == 0L) ride.file.delete() else ride.file.renameTo(file(ride.startMs, FINISHED))
        }
    }

    fun read(ride: Ride): List<Fix> = ride.file.useLines { it.mapNotNull(Fix::parse).toList() }

    /** Slow for a long ride, so it is remembered, also in a file next to it. Only for finished rides. */
    fun summary(ride: Ride): RideSummary = summaries.getOrPut(ride.startMs) {
        savedSummary(ride)?.let { return@getOrPut it }
        val fixes = read(ride)
        RideSummary(trackOf(fixes).meters, if (fixes.isEmpty()) 0.0 else (fixes.last().timeMs - fixes.first().timeMs) / 1000.0)
            .also {
                try {
                    saveNextTo(ride, SUMMARY, "$TRACK_RULES,${it.meters},${it.seconds}")
                } catch (_: IOException) {
                    // The storage is full. It is worked out again next time.
                }
            }
    }

    /** Null if there is none, or if it was made with other rules. */
    private fun savedSummary(ride: Ride): RideSummary? {
        val file = file(ride.startMs, SUMMARY)
        if (!file.exists()) return null
        val (rules, meters, seconds) = file.readText().split(',').takeIf { it.size == 3 } ?: return null
        if (rules != "$TRACK_RULES") return null
        return RideSummary(meters.toDoubleOrNull() ?: return null, seconds.toDoubleOrNull() ?: return null)
    }

    /** The longest finished ride that started before [beforeMs]. Reads every ride that has no [summary] yet, which can take seconds. */
    fun longest(beforeMs: Long = Long.MAX_VALUE): RideLength? = finished().filter { it.startMs < beforeMs }.mapNotNull {
        try {
            RideLength(it, summary(it).meters)
        } catch (_: FileNotFoundException) {
            null // deleted in the meantime
        }
    }.filter { it.meters > 0 }.maxByOrNull { it.meters }

    /** Where the E0 check writes its result. */
    fun report(ride: Ride) = file(ride.startMs, "txt")

    /** What [saveCoverage] stored, unless that was with another [version] of the map data or rules. */
    fun coverage(ride: Ride, version: String): Coverage? {
        val file = file(ride.startMs, COVERAGE)
        if (!file.exists()) return null
        return file.useLines { lines ->
            val rest = lines.iterator()
            if (!rest.hasNext() || rest.next() != version) return null
            rest.asSequence().associate { line ->
                val numbers = line.split(',').map(String::toInt)
                numbers.first() to BitSet().apply { numbers.drop(1).forEach(::set) }
            }
        }
    }

    /** Can always be worked out again from the ride, so it is not exported. */
    fun saveCoverage(ride: Ride, version: String, coverage: Coverage) {
        val lines = coverage.map { (piece, slots) -> "$piece,${slots.stream().toArray().joinToString(",")}" }
        saveNextTo(ride, COVERAGE, (listOf(version) + lines).joinToString("\n"))
    }

    private fun saveNextTo(ride: Ride, ending: String, text: String) {
        val incomplete = file(ride.startMs, "$ending.tmp")
        incomplete.writeText(text)
        // The ride may have been deleted in the meantime. Then nothing of it may stay.
        if (!ride.file.exists() || !incomplete.renameTo(file(ride.startMs, ending))) incomplete.delete()
    }

    fun delete(ride: Ride) {
        ride.file.delete()
        report(ride).delete()
        file(ride.startMs, COVERAGE).delete()
        file(ride.startMs, SUMMARY).delete()
        summaries.remove(ride.startMs)
    }

    /** Writes all finished rides as one GPX file and returns how many there were. */
    fun exportGpx(out: OutputStream): Int {
        val rides = finished()
        out.bufferedWriter().use { writer -> writeGpx(writer, rides.asSequence().map { it.startMs to read(it) }) }
        return rides.size
    }

    /** Adds every track in a GPX file, from this app or another one. Rides that are already here stay as they are. */
    fun importGpx(input: InputStream): ImportResult {
        var added = 0
        var known = 0
        var untimed = 0
        fun result(error: String?) = ImportResult(added, known, untimed, error)
        try {
            readGpx(input) { startMs, fixes ->
                if (startMs == null) untimed++ else if (add(startMs, fixes)) added++ else known++
            }
        } catch (e: SAXException) {
            return result(e.message.orEmpty())
        } catch (e: IOException) {
            return result(e.message.orEmpty())
        }
        return result(null)
    }

    /** False if the ride is already here. */
    private fun add(startMs: Long, fixes: List<Fix>): Boolean {
        val target = file(startMs, FINISHED)
        if (target.length() > 0 || file(startMs, UNFINISHED).exists()) return false
        dir.mkdirs()
        // Renamed once complete, so a full disk or a killed app never leaves half a ride.
        val incomplete = file(startMs, "tmp")
        incomplete.bufferedWriter().use { out -> fixes.forEach { out.write(it.toLine() + "\n") } }
        if (!incomplete.renameTo(target)) throw IOException("could not save the ride")
        return true
    }

    private fun file(startMs: Long, ending: String) = File(dir, "$startMs.$ending")

    private fun rides(ending: String) = dir.listFiles().orEmpty().filter { it.extension == ending }
        .mapNotNull { file -> file.nameWithoutExtension.toLongOrNull()?.let { Ride(it, file) } }

    private companion object {
        const val FINISHED = "csv"
        const val UNFINISHED = "rec"
        const val COVERAGE = "cover"
        const val SUMMARY = "summary"
    }
}
