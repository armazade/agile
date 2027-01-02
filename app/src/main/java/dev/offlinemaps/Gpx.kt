package dev.offlinemaps

import java.io.InputStream
import java.io.Writer
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/** Marks what GPX itself has no place for. Other apps skip it. */
private const val NAMESPACE = "urn:offlinemaps:ride:1"

/**
 * Writes one track per ride, each given as its start and its readings. Nothing is left out or
 * rounded, because this is the only backup of the rides.
 */
fun writeGpx(out: Writer, rides: Sequence<Pair<Long, List<Fix>>>) {
    out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    out.write("<gpx version=\"1.1\" creator=\"Offline Maps\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:om=\"$NAMESPACE\">\n")
    for ((startMs, fixes) in rides) {
        out.write("<trk><extensions><om:ride start=\"$startMs\"/></extensions><trkseg>\n")
        for (fix in fixes) {
            out.write("<trkpt lat=\"${fix.point.lat.plain()}\" lon=\"${fix.point.lon.plain()}\">")
            out.write("<time>${Instant.ofEpochMilli(fix.timeMs)}</time>")
            out.write("<extensions><om:fix accuracy=\"${fix.accuracy}\" speed=\"${fix.speed}\" screen=\"${if (fix.screenOn) 1 else 0}\"/></extensions>")
            out.write("</trkpt>\n")
        }
        out.write("</trkseg></trk>\n")
    }
    out.write("</gpx>\n")
}

/** GPX does not allow numbers like 1.0E-4. */
internal fun Double.plain() = toBigDecimal().toPlainString()

/**
 * Calls [onRide] with the start and the readings of each track, as soon as it has been read.
 * Points without a time are left out; the start is null if that leaves none.
 */
fun readGpx(input: InputStream, onRide: (startMs: Long?, fixes: List<Fix>) -> Unit) {
    val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
    factory.newSAXParser().parse(input, GpxHandler(onRide))
}

private class GpxHandler(private val onRide: (Long?, List<Fix>) -> Unit) : DefaultHandler() {
    private val open = ArrayDeque<String>()
    private val text = StringBuilder()

    private var start: Long? = null
    private var fixes = mutableListOf<Fix>()

    private var point: GeoPoint? = null
    private var timeMs: Long? = null
    private var accuracy = 0f // Android's value for "unknown", like the speed
    private var speed = 0f
    private var screenOn = false

    override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
        open.addLast(name)
        text.clear()
        fun number(attribute: String) = attributes.getValue(attribute)?.toDoubleOrNull()?.takeIf(Double::isFinite)
        when {
            name == "trk" -> {
                start = null
                fixes = mutableListOf()
            }
            name == "trkpt" -> {
                val lat = number("lat")
                val lon = number("lon")
                point = if (lat != null && lon != null) GeoPoint(lat, lon) else null
                timeMs = null
                accuracy = 0f
                speed = 0f
                screenOn = false
            }
            uri == NAMESPACE && name == "ride" -> start = attributes.getValue("start")?.toLongOrNull()
            uri == NAMESPACE && name == "fix" -> {
                accuracy = number("accuracy")?.toFloat() ?: 0f
                speed = number("speed")?.toFloat() ?: 0f
                screenOn = attributes.getValue("screen") == "1"
            }
        }
    }

    override fun characters(chars: CharArray, from: Int, length: Int) {
        text.appendRange(chars, from, from + length)
    }

    override fun endElement(uri: String, name: String, qName: String) {
        open.removeLast()
        when (name) {
            "time" -> if (open.lastOrNull() == "trkpt") timeMs = parseTime(text.trim())
            "trkpt" -> fixes += Fix(timeMs ?: return, point ?: return, accuracy, speed, screenOn)
            "trk" -> onRide(fixes.firstOrNull()?.let { start ?: it.timeMs }, fixes)
        }
    }

    private fun parseTime(text: CharSequence) = try {
        OffsetDateTime.parse(text).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }
}
