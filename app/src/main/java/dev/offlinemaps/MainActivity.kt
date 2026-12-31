package dev.offlinemaps

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The map is light, so the system bars always need dark icons.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)

        val app = application as OfflineMapsApp
        val map = MapLibreSource(app, app.region, app.mapsDir)
        val gps = GpsPositions(applicationContext)
        setContent {
            val recording by RideRecorder.recording.collectAsState()
            MaterialTheme(lightColorScheme()) {
                MapScreen(
                    map, app.router, app.search, gps, app.region,
                    recording = recording != null,
                    onRide = { startActivity(Intent(this, RideActivity::class.java)) },
                )
            }
        }
    }
}
