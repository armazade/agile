package dev.offlinemaps

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val openRides = Channel<Unit>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The map is light, so the system bars always need dark icons.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) openRidesIfAsked(intent)

        val app = application as OfflineMapsApp
        val map = MapLibreSource(app, app.region, app.mapsDir)
        val gps = GpsPositions(applicationContext)
        val ridesAsked = openRides.receiveAsFlow()
        setContent {
            MaterialTheme(lightColorScheme()) {
                MapScreen(map, app.router, app.search, gps, app.region, app.places, app.rides, app.explorer, ridesAsked)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRidesIfAsked(intent)
    }

    private fun openRidesIfAsked(intent: Intent) {
        if (intent.action == ACTION_RIDES) openRides.trySend(Unit)
    }

    companion object {
        private const val ACTION_RIDES = "rides"

        /** Opens the app with the list of rides, going back to it if it is already open. */
        fun showRides(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_RIDES)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
