package dev.offlinemaps

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.xml.sax.SAXException

/** [known] places were already here. */
data class PlacesImported(val added: Int, val known: Int)

/**
 * The saved places, all in [file]. There is no other copy of them, so each change writes a complete new
 * file and replaces the old one only once that can be read back. Everything here except [places] reads or
 * writes files, so keep it off the main thread.
 */
class PlaceStore(private val file: File) {
    private val current = MutableStateFlow<SavedPlaces?>(null)

    /** Null until [load]. */
    val places: StateFlow<SavedPlaces?> = current.asStateFlow()

    /** Does nothing if they are there already. After a failure it tries again. */
    @Synchronized
    fun load() {
        if (current.value is SavedPlaces.Found) return
        current.value = try {
            SavedPlaces.Found(if (file.exists()) file.inputStream().use(::readPlaces) else emptyList())
        } catch (e: SAXException) {
            SavedPlaces.Failed(e.message.orEmpty())
        } catch (e: IOException) {
            SavedPlaces.Failed(e.message.orEmpty())
        }
    }

    /**
     * Adds a place, or changes the one with the same id. If it becomes Home or Work, the place that was
     * moves to the favourites. Throws an [IOException] if it could not be saved; then nothing has changed.
     * Returns what was saved.
     */
    fun save(place: SavedPlace): SavedPlace {
        val saved = place.copy(
            name = place.name.clean(),
            group = (place.group as? Group.Named)?.let { Group.Named(it.name.clean()) } ?: place.group,
            place = place.place.run {
                copy(name = name.clean(), kind = kind.clean(), district = district.clean(), postcode = postcode.clean())
            },
        )
        require(saved.name.isNotEmpty())
        change { before ->
            val others = before.map { if (it.id != saved.id && saved.group.isTaken(it)) it.copy(group = Group.FAVOURITES) else it }
            if (others.any { it.id == saved.id }) others.map { if (it.id == saved.id) saved else it } else others + saved
        }
        return saved
    }

    /** Throws an [IOException] if that could not be saved; then the place is still there. */
    fun delete(id: String) = change { before -> before.filter { it.id != id } }

    /** Returns how many places there were. */
    fun exportGpx(out: OutputStream): Int {
        val places = found()
        out.bufferedWriter().use { writePlaces(it, places) }
        return places.size
    }

    /**
     * Adds the places in a GPX file, from this app or another one. What is already here stays as it is, also
     * Home and Work: another one in the file is added to the favourites. Throws a [SAXException] or an
     * [IOException] if the file cannot be read completely or the places not be saved; then none is added.
     */
    fun importGpx(input: InputStream): PlacesImported {
        val incoming = readPlaces(input)
        var added = 0
        change { before ->
            val all = before.toMutableList()
            for (place in incoming) {
                if (all.any { it.id == place.id || it.name == place.name && it.place.point == place.place.point }) continue
                all += if (all.any { place.group.isTaken(it) }) place.copy(group = Group.FAVOURITES) else place
            }
            added = all.size - before.size
            all
        }
        return PlacesImported(added, incoming.size - added)
    }

    /** Whether [by] has a place of which there is only one. */
    private fun Group.isTaken(by: SavedPlace) = this !is Group.Named && by.group == this

    private fun found(): List<SavedPlace> {
        load()
        return when (val now = checkNotNull(current.value)) {
            is SavedPlaces.Found -> now.places
            is SavedPlaces.Failed -> throw IOException(now.reason)
        }
    }

    @Synchronized
    private fun change(edit: (List<SavedPlace>) -> List<SavedPlace>) {
        val before = found()
        val after = edit(before)
        if (after == before) return
        val incomplete = File(file.path + ".tmp")
        file.absoluteFile.parentFile?.mkdirs()
        FileOutputStream(incomplete).use { out ->
            out.writer().apply { writePlaces(this, after) }.flush()
            out.fd.sync() // or an empty battery could leave the new name on an empty file
        }
        val complete = try {
            incomplete.inputStream().use(::readPlaces) == after
        } catch (_: SAXException) {
            false
        }
        if (!complete || !incomplete.renameTo(file)) throw IOException("the places could not be written")
        current.value = SavedPlaces.Found(after)
    }
}
