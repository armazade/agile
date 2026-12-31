package dev.offlinemaps

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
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
import java.io.IOException
import java.io.Writer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What is being recorded right now. [last] is the newest reading since the app was started. */
data class Recording(val startMs: Long, val last: Fix? = null)

/**
 * Saves GPS readings to the unfinished ride of the [RideStore] while a ride is on, also with the
 * screen off. Start it only while the app is on screen: Android then allows location without the
 * background location permission. If Android kills the app, it starts this again and the ride
 * goes on in the same file.
 */
class RideRecorder : Service(), LocationListener {
    private var writer: Writer? = null
    private val rides by lazy { (application as OfflineMapsApp).rides }
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?) = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // No intent means that Android started this again after the app was killed.
        if (intent?.action == ACTION_STOP || (intent == null && rides.unfinished() == null)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (writer != null) return START_STICKY
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.ride_channel), NotificationManager.IMPORTANCE_LOW),
        )
        try {
            // With only the rough location, readings are too inaccurate to be of any use.
            if (!GpsPositions(this).precise()) throw SecurityException("no permission for the precise location")
            startForeground(RECORDING_ID, recordingNotification(R.string.ride_private), FOREGROUND_SERVICE_TYPE_LOCATION)
            locations.requestLocationUpdates(GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
        } catch (e: RuntimeException) {
            // For example, the location permission was taken away. The ride stays unfinished.
            Log.w(TAG, "recording could not start", e)
            notifications.notify(INTERRUPTED_ID, interruptedNotification())
            stopSelf()
            return START_NOT_STICKY
        }
        notifications.cancel(INTERRUPTED_ID)
        val ride = rides.begin(System.currentTimeMillis())
        writer = rides.writer(ride)
        current.value = Recording(ride.startMs)
        Log.i(TAG, "recording ${if (intent == null) "again after the app was killed" else "started"}, battery saver ${power.isPowerSaveMode}")
        return START_STICKY
    }

    override fun onLocationChanged(location: Location) {
        val fix = Fix(
            location.time, GeoPoint(location.latitude, location.longitude),
            location.accuracy, location.speed, power.isInteractive,
        )
        try {
            // Flushed every time, so a killed app loses at most one reading.
            writer?.run { write(fix.toLine() + "\n"); flush() }
        } catch (e: IOException) {
            // For example, the storage is full. The next reading tries again.
            Log.e(TAG, "a reading was not saved", e)
            notifications.notify(RECORDING_ID, recordingNotification(R.string.ride_not_saved))
        }
        current.value = current.value?.copy(last = fix)
    }

    override fun onProviderEnabled(provider: String) {
        notifications.notify(RECORDING_ID, recordingNotification(R.string.ride_private))
    }

    override fun onProviderDisabled(provider: String) {
        Log.w(TAG, "location was turned off")
        notifications.notify(RECORDING_ID, recordingNotification(R.string.location_off))
    }

    @Deprecated("Never called since Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onDestroy() {
        locations.removeUpdates(this)
        val writer = writer ?: return // never got to record
        try {
            writer.close()
        } catch (e: IOException) {
            Log.e(TAG, "the end of the ride was not saved", e)
        }
        rides.finish()
        current.value = null
        Log.i(TAG, "recording stopped")
    }

    private fun recordingNotification(text: Int) = notification(R.string.recording_your_ride, text)
        .setOngoing(true)
        .addAction(
            Notification.Action.Builder(
                null, getString(R.string.stop_recording),
                PendingIntent.getService(this, 0, Intent(this, RideRecorder::class.java).setAction(ACTION_STOP), FLAG_IMMUTABLE),
            ).build(),
        )
        .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
        .build()

    private fun interruptedNotification() =
        notification(R.string.ride_interrupted, R.string.tap_to_continue).setAutoCancel(true).build()

    private fun notification(title: Int, text: Int) = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_my_location)
        .setContentTitle(getString(title))
        .setContentText(getString(text))
        .setContentIntent(PendingIntent.getActivity(this, 0, MainActivity.showRides(this), FLAG_IMMUTABLE))

    companion object {
        private const val TAG = "Ride"
        private const val CHANNEL = "ride"
        private const val RECORDING_ID = 1
        private const val INTERRUPTED_ID = 2
        private const val ACTION_STOP = "stop"
        private val current = MutableStateFlow<Recording?>(null)

        /** Null while nothing is being recorded. */
        val recording: StateFlow<Recording?> = current.asStateFlow()

        /** Goes on with the unfinished ride if there is one. */
        fun start(context: Context) { context.startForegroundService(Intent(context, RideRecorder::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, RideRecorder::class.java)) }
    }
}
