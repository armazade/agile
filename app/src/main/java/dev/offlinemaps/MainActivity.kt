package dev.offlinemaps

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The map is light, so the system bars always need dark icons.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)

        val region = Region.current
        val dataDir = checkNotNull(getExternalFilesDir(null)) { "device storage is not available" }
        val map = MapLibreSource(applicationContext, region, dataDir)
        val gps = GpsPositions(applicationContext)
        setContent {
            MaterialTheme(lightColorScheme()) { MapScreen(map, gps, region) }
        }
    }
}
