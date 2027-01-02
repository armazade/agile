package dev.offlinemaps

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.coroutines.flow.Flow

data class GeoPoint(val lat: Double, val lon: Double) {
    /** In a straight line. Treats the earth as flat, good enough within a city. */
    fun metersTo(other: GeoPoint): Double {
        val north = (other.lat - lat) * METERS_PER_DEGREE
        val east = (other.lon - lon) * METERS_PER_DEGREE * cos(Math.toRadians(lat))
        return hypot(north, east)
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_200.0
    }
}

/** Where the phone is. [accuracy] is the radius in metres the system is 68% sure of. */
data class Position(val point: GeoPoint, val accuracy: Float)

/** A line to draw, in pieces that need not touch. [color] is an Android colour, [width] is in dp. */
data class MapLine(val parts: List<List<GeoPoint>>, val color: Int, val width: Float)

/**
 * The [places] of one [category], closest first. If [fit], the map moves to show all of them, otherwise
 * only if none is in view, and then to the first. Made once per choice: the map moves once for each object.
 */
class PlacesOnMap(val category: Category, val places: List<Place>, val fit: Boolean)

/** The map engine. Screens use only this, so the engine can be replaced. */
interface MapSource {
    /** Credit that the map data and style licences require on screen. */
    val attribution: String

    /**
     * Draws the map with a dot at [position]. While [following], the camera stays on the dot;
     * [onFollowingLost] is called when the user moves the map away.
     * [routes] are drawn as lines, the one at [chosen] on top and in a stronger colour. The camera moves to show all of
     * them whenever they change, but not when another is chosen. [onRoute] is called with the index of another one that is tapped.
     * [lines] are drawn in order, the last on top. The camera moves to show the first when it changes.
     * Unless [lit] is null, the map is dim except for these lines. They are drawn below the route.
     * [places] are marked with the icon of their category, and grouped where they are close together. They take
     * the place of the places that are part of the map. [saved] are always marked, with the icon of their group.
     * [onPlace] is called when one of all these is tapped; those that are part of the map have no district,
     * postcode or category, and saved ones have the user's name.
     * [pin] is marked. The camera moves to each point in [moves], which ends the following.
     * [onCenter] gets the map centre at the start and whenever the map comes to rest. [onRendered] is called once, when the
     * map is on screen: work that can wait should start then. [padding] is the part of the edges covered by bars and panels.
     */
    @Composable
    fun Map(
        position: Position?,
        following: Boolean,
        pin: GeoPoint?,
        routes: List<Route>,
        chosen: Int,
        lines: List<MapLine>,
        lit: List<List<GeoPoint>>?,
        places: PlacesOnMap?,
        saved: List<SavedPlace>,
        moves: Flow<GeoPoint>,
        onCenter: (GeoPoint) -> Unit,
        onFollowingLost: () -> Unit,
        onLongPress: (GeoPoint) -> Unit,
        onPlace: (Place) -> Unit,
        onRoute: (Int) -> Unit,
        onError: (String) -> Unit,
        onRendered: () -> Unit,
        padding: PaddingValues,
        modifier: Modifier,
    )
}
