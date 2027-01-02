package dev.offlinemaps

import android.app.Application
import java.io.File

/** Holds what must outlive the screen. */
class OfflineMapsApp : Application() {
    val region = Region.current
    val mapsDir: File by lazy { checkNotNull(getExternalFilesDir(null)) { "device storage is not available" } }
    private val valhalla by lazy { ValhallaRouter(this, region, mapsDir) }
    val router: Router get() = valhalla
    val matcher: TrackMatcher get() = valhalla

    /** Private to the app, unlike the map data: a ride shows where someone lives. */
    val rides by lazy { RideStore(File(filesDir, "rides")) }

    /** Private to the app too. */
    val places by lazy { PlaceStore(File(filesDir, "places.gpx")) }
    val explorer by lazy { Explorer(rides, matcher, SqliteStreets(region, mapsDir)) }
    val search: PlaceSearch by lazy { RustPlaceSearch(region, mapsDir) }
}
