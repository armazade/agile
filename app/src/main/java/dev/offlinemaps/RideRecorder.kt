package dev.offlinemaps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationManager.GPS_PROVIDER
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import java.io.File
import java.io.Writer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What is being recorded right now. */
data class Recording(val startMs: Long, val fixes: Int = 0, val last: Fix? = null)

/**
 * E0 spike. Saves GPS readings to a file while a ride is on, also with the screen off.
 * Start it only while the app is on screen: Android then allows location without the
 * background location permission.
 */
class RideRecorder : Service(), LocationListener {
    private var writer: Writer? = null
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }

    override fun onBind(intent: Intent?) = null

    @SuppressLint("MissingPermission") // checked by the screen before it starts this
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(), FOREGROUND_SERVICE_TYPE_LOCATION)
        if (writer != null) return START_NOT_STICKY
        val start = System.currentTimeMillis()
        writer = File(ridesDir(this), "$start.csv").writer()
        current.value = Recording(start)
        locations.requestLocationUpdates(GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        Log.i(TAG, "recording started, battery saver ${power.isPowerSaveMode}")
        return START_NOT_STICKY // Android may not give a restarted service any location
    }

    override fun onLocationChanged(location: Location) {
        val fix = Fix(
            location.time, GeoPoint(location.latitude, location.longitude),
            location.accuracy, location.speed, power.isInteractive,
        )
        // Flushed every time, so a killed app loses at most one reading.
        writer?.run { write(fix.toLine() + "\n"); flush() }
        current.value = current.value?.let { Recording(it.startMs, it.fixes + 1, fix) }
    }

    // Android 10 has no defaults for these.
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) { Log.w(TAG, "location was turned off") }
    @Deprecated("Never called since Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onDestroy() {
        locations.removeUpdates(this)
        writer?.close()
        Log.i(TAG, "recording stopped after ${current.value?.fixes} readings")
        current.value = null
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Ride recording", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, RideActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_my_location)
            .setContentTitle("Recording your ride")
            .setContentText("Stays on this phone. Tap to stop.")
            .setContentIntent(open)
            .setOngoing(true)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    companion object {
        private const val TAG = "Ride"
        private const val CHANNEL = "ride"
        private val current = MutableStateFlow<Recording?>(null)

        /** Null while nothing is being recorded. */
        val recording: StateFlow<Recording?> = current.asStateFlow()

        /** Private to the app, unlike the map data: a ride shows where someone lives. */
        fun ridesDir(context: Context) = File(context.filesDir, "rides").apply { mkdirs() }

        fun start(context: Context) { context.startForegroundService(Intent(context, RideRecorder::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, RideRecorder::class.java)) }
    }
}
