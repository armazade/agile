package dev.offlinemaps

/** Decodes the line format of Valhalla and `streets.db`: Google's polyline encoding, but with six decimals instead of five. */
fun decodePolyline(encoded: String): List<GeoPoint> {
    var index = 0
    fun next(): Int {
        var result = 0
        var shift = 0
        do {
            val chunk = encoded[index++].code - 63
            result = result or ((chunk and 0x1f) shl shift)
            shift += 5
        } while (chunk >= 0x20)
        return if (result and 1 != 0) (result shr 1).inv() else result shr 1
    }

    var lat = 0
    var lon = 0
    return buildList {
        while (index < encoded.length) {
            lat += next()
            lon += next()
            add(GeoPoint(lat / 1e6, lon / 1e6))
        }
    }
}
