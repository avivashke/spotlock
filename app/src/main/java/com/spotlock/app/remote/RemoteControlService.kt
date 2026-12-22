package com.spotlock.app.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.spotlock.app.MainActivity
import com.spotlock.app.data.Spot
import com.spotlock.app.data.SpotStore
import com.spotlock.app.mock.ActiveState
import com.spotlock.app.mock.MockLocationService
import com.spotlock.app.mock.MockStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps the phone in touch with the relay so a browser can send orders.
 * It sends the spot list and reads back the commands every three seconds.
 */
class RemoteControlService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private val acked = mutableListOf<String>()

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, buildNotification())
        if (loop?.isActive != true) {
            loop = scope.launch { poll() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        loop?.cancel()
        loop = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun poll() {
        val store = SpotStore(this)
        while (currentCoroutineContext().isActive) {
            val code = Remote.code(this)
            if (code == null || !Remote.isEnabled(this)) {
                delay(3000L)
                continue
            }

            val body = JSONObject()
                .put("code", code)
                .put("state", stateJson(store))
                .put("acked", JSONArray(acked.toList()))

            val reply = Http.postJson("${Remote.BASE}/sync?code=$code", body.toString())
            if (reply != null) {
                acked.clear()
                try {
                    val commands = JSONObject(reply).optJSONArray("commands")
                    if (commands != null) {
                        for (i in 0 until commands.length()) {
                            val cmd = commands.optJSONObject(i) ?: continue
                            apply(cmd, store)
                            cmd.optString("id")
                                .takeIf { it.isNotEmpty() }
                                ?.let { acked.add(it) }
                        }
                    }
                } catch (e: Exception) {
                    // One bad command must not stop the link.
                }
            }

            delay(3000L)
        }
    }

    private fun stateJson(store: SpotStore): JSONObject {
        val arr = JSONArray()
        store.load().forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("lat", s.lat)
                    .put("lon", s.lon)
                    .put("address", s.address)
            )
        }
        return JSONObject()
            .put("spots", arr)
            .put("activeId", ActiveState.activeSpotId ?: JSONObject.NULL)
            .put("running", ActiveState.running)
            .put("message", ActiveState.message ?: JSONObject.NULL)
    }

    private fun apply(cmd: JSONObject, store: SpotStore) {
        when (cmd.optString("type")) {
            "activate" -> activate(store, cmd.optString("spotId"))

            "stop" -> {
                MockLocationService.stop(this)
                ActiveState.activeSpotId = null
            }

            "delete" -> {
                val id = cmd.optString("spotId")
                store.save(store.load().filterNot { it.id == id })
                if (ActiveState.activeSpotId == id) {
                    MockLocationService.stop(this)
                    ActiveState.activeSpotId = null
                }
            }

            "add" -> {
                val lat = cmd.optDouble("lat", Double.NaN)
                val lon = cmd.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) return
                if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return
                val name = cmd.optString("name").ifBlank { "Spot" }.take(60)
                val address = cmd.optString("address").trim().take(200)
                store.save(store.load() + Spot.create(name, lat, lon, address))
            }
        }
    }

    private fun activate(store: SpotStore, spotId: String) {
        val spot = store.load().firstOrNull { it.id == spotId } ?: return
        if (!MockStatus.isSelected(this)) {
            ActiveState.message =
                "Select SpotLock as the mock location app on the phone, then try again."
            return
        }
        try {
            MockLocationService.start(this, spot.lat, spot.lon)
            ActiveState.activeSpotId = spot.id
        } catch (e: Exception) {
            ActiveState.message =
                "Android blocked the start. Open SpotLock once on the phone, then try again."
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Remote control",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the link to the browser open."
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val code = Remote.code(this) ?: ""
        return builder
            .setContentTitle("Remote control is on")
            .setContentText("Code $code. Turn it off in Setup.")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.spotlock.app.REMOTE_STOP"
        private const val CHANNEL_ID = "remote_control"
        private const val NOTIFICATION_ID = 43

        fun start(context: Context) {
            val intent = Intent(context, RemoteControlService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, RemoteControlService::class.java)
                .setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
