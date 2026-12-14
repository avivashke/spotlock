package com.spotlock.app.mock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.spotlock.app.MainActivity
import com.spotlock.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the injected location alive while the app is in the background by
 * re-sending the coordinate every second.
 */
class MockLocationService : Service() {

    private lateinit var engine: MockLocationEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    override fun onCreate() {
        super.onCreate()
        engine = MockLocationEngine(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val lat = intent?.getDoubleExtra(EXTRA_LAT, Double.NaN) ?: Double.NaN
        val lon = intent?.getDoubleExtra(EXTRA_LON, Double.NaN) ?: Double.NaN
        if (lat.isNaN() || lon.isNaN()) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification(lat, lon))

        try {
            engine.start(lat, lon)
        } catch (e: SecurityException) {
            ActiveState.running = false
            ActiveState.message =
                "SpotLock is not selected as the mock location app yet. Open Setup and follow the steps."
            stopSelf()
            return START_NOT_STICKY
        }

        ActiveState.running = true
        ActiveState.message = null

        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(1000L)
                try {
                    engine.push()
                } catch (e: SecurityException) {
                    ActiveState.running = false
                    ActiveState.message = "Lost mock location permission. Open Setup and select SpotLock again."
                    stopSelf()
                    return@launch
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.cancel()
        ticker = null
        engine.stop()
        ActiveState.running = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Location hold",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows which saved spot is active."
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(lat: Double, lon: Double): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MockLocationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("SpotLock is holding a location")
            .setContentText(com.spotlock.app.data.Spot.formatCoords(lat, lon))
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stop
                ).build()
            )
            .build()
    }

    companion object {
        const val ACTION_START = "com.spotlock.app.START"
        const val ACTION_STOP = "com.spotlock.app.STOP"
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        private const val CHANNEL_ID = "location_hold"
        private const val NOTIFICATION_ID = 42

        fun start(context: Context, lat: Double, lon: Double) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LAT, lat)
                putExtra(EXTRA_LON, lon)
            }
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MockLocationService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
