package dev.offlinemaps

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationManager.GPS_PROVIDER
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** [position] is null until the first fix. [enabled] is false when location is off in Android. */
data class GpsState(val enabled: Boolean, val position: Position? = null)

/**
 * Positions from the phone's own GPS receiver. The network provider is left out on purpose:
 * it may send nearby Wi-Fi and cell ids to a location service.
 */
class GpsPositions(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    fun permitted() = PERMISSIONS.any { context.checkSelfPermission(it) == PERMISSION_GRANTED }

    /** Whether the exact position may be used, not only the rough area. */
    fun precise() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

    fun enabled() = GPS_PROVIDER in manager.allProviders && manager.isProviderEnabled(GPS_PROVIDER)

    /** GPS runs only while this is collected. Collect it only when [permitted]. */
    @SuppressLint("MissingPermission")
    fun updates(): Flow<GpsState> = callbackFlow {
        // All methods are overridden because Android 10 has no defaults for them.
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { trySend(GpsState(true, location.toPosition())) }
            override fun onProviderEnabled(provider: String) { trySend(GpsState(true)) }
            override fun onProviderDisabled(provider: String) { trySend(GpsState(false)) }
            @Deprecated("Never called since Android 10")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        val hasGps = GPS_PROVIDER in manager.allProviders
        val last = if (hasGps) manager.getLastKnownLocation(GPS_PROVIDER)?.takeIf { it.ageMs() < MAX_AGE_MS } else null
        trySend(GpsState(enabled(), last?.toPosition()))
        if (hasGps) manager.requestLocationUpdates(GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        awaitClose { manager.removeUpdates(listener) }
    }

    private fun Location.ageMs() = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000
    private fun Location.toPosition() = Position(GeoPoint(latitude, longitude), accuracy)

    companion object {
        val PERMISSIONS = arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
        private const val MAX_AGE_MS = 60_000L
    }
}
