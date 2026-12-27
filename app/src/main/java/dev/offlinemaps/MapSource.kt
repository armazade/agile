package dev.offlinemaps

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.Flow

data class GeoPoint(val lat: Double, val lon: Double)

/** Where the phone is. [accuracy] is the radius in metres the system is 68% sure of. */
data class Position(val point: GeoPoint, val accuracy: Float)

/** The map engine. Screens use only this, so the engine can be replaced. */
interface MapSource {
    /** Credit that the map data and style licences require on screen. */
    val attribution: String

    /**
     * Draws the map with a dot at [position]. While [following], the camera stays on the dot;
     * [onFollowingLost] is called when the user moves the map away.
     * [route] is drawn as a line, and the camera moves to show all of it whenever it changes.
     * [pin] is marked. The camera moves to each point in [moves], which ends the following.
     * [onCenter] gets the map centre at the start and whenever the map comes to rest. [padding] is the part of the edges covered by bars and panels.
     */
    @Composable
    fun Map(
        position: Position?,
        following: Boolean,
        pin: GeoPoint?,
        route: Route?,
        moves: Flow<GeoPoint>,
        onCenter: (GeoPoint) -> Unit,
        onFollowingLost: () -> Unit,
        onLongPress: (GeoPoint) -> Unit,
        onError: (String) -> Unit,
        padding: PaddingValues,
        modifier: Modifier,
    )
}
