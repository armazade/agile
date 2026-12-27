package dev.offlinemaps

import android.app.Application
import java.io.File

/** Holds what must outlive the screen. */
class OfflineMapsApp : Application() {
    val region = Region.current
    val mapsDir: File by lazy { checkNotNull(getExternalFilesDir(null)) { "device storage is not available" } }
    val router: Router by lazy { ValhallaRouter(this, region, mapsDir) }
    val search: PlaceSearch by lazy { RustPlaceSearch(region, mapsDir) }
}
