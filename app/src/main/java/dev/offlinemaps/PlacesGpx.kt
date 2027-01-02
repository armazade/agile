package dev.offlinemaps

import java.io.InputStream
import java.io.Writer
import java.util.Locale
import java.util.UUID
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/** Marks what GPX itself has no place for. Other apps skip it. */
private const val NAMESPACE = "urn:offlinemaps:place:1"

/** Writes one waypoint per place, which other map apps can read. Used for the saved places themselves and for the export. */
fun writePlaces(out: Writer, places: List<SavedPlace>) {
    out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    out.write("<gpx version=\"1.1\" creator=\"Offline Maps\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:om=\"$NAMESPACE\">\n")
    for (saved in places) {
        val place = saved.place
        val group = when (saved.group) {
            Group.Home -> HOME
            Group.Work -> WORK
            is Group.Named -> LIST
        }
        val details = listOf(
            "id" to saved.id, "group" to group, "list" to (saved.group as? Group.Named)?.name.orEmpty(),
            "name" to place.name, "kind" to place.kind, "district" to place.district, "postcode" to place.postcode,
            "category" to place.category?.name.orEmpty(),
        )
        out.write("<wpt lat=\"${place.point.lat.plain()}\" lon=\"${place.point.lon.plain()}\"><name>${saved.name.escaped()}</name>")
        out.write("<extensions><om:place${details.joinToString("") { (key, value) -> " $key=\"${value.escaped()}\"" }}/></extensions></wpt>\n")
    }
    out.write("</gpx>\n")
}

/**
 * Reads every waypoint, also from another app. Fails on anything that is not complete or not GPX, because
 * leaving out a place here would lose it with the next change.
 */
fun readPlaces(input: InputStream): List<SavedPlace> {
    val handler = PlacesHandler()
    SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().parse(input, handler)
    return handler.places
}

/** On one line and without what XML cannot hold, such as control characters. */
fun String.clean(): String {
    val kept = StringBuilder()
    codePoints().forEach {
        when {
            Character.isISOControl(it) || Character.isWhitespace(it) -> kept.append(' ')
            it in 0xd800..0xdfff || it == 0xfffe || it == 0xffff -> Unit
            else -> kept.appendCodePoint(it)
        }
    }
    return kept.trim().toString()
}

private fun String.escaped() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private class PlacesHandler : DefaultHandler() {
    val places = mutableListOf<SavedPlace>()
    private val open = ArrayDeque<String>()
    private val text = StringBuilder()

    private var point: GeoPoint? = null
    private var name = ""
    private var details = emptyMap<String, String>()

    override fun startElement(uri: String, local: String, qName: String, attributes: Attributes) {
        if (open.isEmpty() && local != "gpx") throw SAXException("not a GPX file")
        open.addLast(local)
        text.clear()
        if (local == "wpt") {
            point = GeoPoint(attributes.degrees("lat", 90.0), attributes.degrees("lon", 180.0))
            name = ""
            details = emptyMap()
        } else if (uri == NAMESPACE && local == "place") {
            details = (0..<attributes.length).associate { attributes.getLocalName(it) to attributes.getValue(it) }
        }
    }

    private fun Attributes.degrees(attribute: String, limit: Double) =
        getValue(attribute)?.toDoubleOrNull()?.takeIf { it in -limit..limit } ?: throw SAXException("a place has no valid position")

    override fun characters(chars: CharArray, from: Int, length: Int) {
        text.appendRange(chars, from, from + length)
    }

    override fun endElement(uri: String, local: String, qName: String) {
        open.removeLast()
        when (local) {
            "name" -> if (open.lastOrNull() == "wpt") name = text.toString().clean()
            "wpt" -> places += place(checkNotNull(point))
        }
    }

    private fun place(at: GeoPoint): SavedPlace {
        fun detail(key: String) = details[key].orEmpty().clean()
        val title = name.ifEmpty { "%.5f, %.5f".format(Locale.ROOT, at.lat, at.lon) }
        val group = when (detail("group")) {
            HOME -> Group.Home
            WORK -> Group.Work
            else -> Group.Named(detail("list"))
        }
        val category = Category.entries.find { it.name == detail("category") }
        val original = if (details.isEmpty()) title else detail("name")
        val place = Place(original, detail("kind"), detail("district"), detail("postcode"), at, category)
        return SavedPlace(detail("id").ifEmpty { UUID.randomUUID().toString() }, title, group, place)
    }
}

private const val HOME = "home"
private const val WORK = "work"
private const val LIST = "list"
