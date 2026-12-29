package com.devbangs.orbit

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/**
 * Keeps the camera and microphone running while someone on stage is in another app. Without it Android
 * silences both the moment a gaming host opens their game.
 */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopped.tryEmit(Unit); stopSelf(); return START_NOT_STICKY }
        val host = intent?.getStringExtra("listen")
        val started = runCatching {
            if (host != null) ServiceCompat.startForeground(this, NOTIFICATION_ID, listening(this, host, intent.getStringExtra("title").orEmpty()), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
            else ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, "You're live on Orbit"), types(this))
        }.isSuccess
        if (!started) stopSelf()
        return START_NOT_STICKY
    }

    /** Swiping Orbit away ends the live. Otherwise viewers sit in an empty room that says LIVE. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = applicationContext
        thread(name = "end-live") {
            runBlocking { LiveHosting.endLeftover(app) }
            stopSelf()
        }
    }

    companion object {
        private const val CHANNEL = "live"
        private const val NOTIFICATION_ID = 4101
        const val SCREEN_NOTIFICATION_ID = 4102

        private fun allowed(c: Context, permission: String) =
            ContextCompat.checkSelfPermission(c, permission) == PackageManager.PERMISSION_GRANTED

        /** Android refuses a service that names a type the person has not allowed. */
        private fun types(c: Context): Int {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
            var types = 0
            if (allowed(c, Manifest.permission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (allowed(c, Manifest.permission.RECORD_AUDIO)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            return types
        }

        fun start(c: Context) {
            if (!allowed(c, Manifest.permission.CAMERA) && !allowed(c, Manifest.permission.RECORD_AUDIO)) return
            runCatching { ContextCompat.startForegroundService(c, Intent(c, LiveService::class.java)) }
        }

        /** Somebody only listens. The sound of a live goes on with the phone locked, and a notice says so. */
        fun listen(c: Context, host: String, title: String) {
            runCatching { ContextCompat.startForegroundService(c, Intent(c, LiveService::class.java).putExtra("listen", host).putExtra("title", title)) }
        }

        private const val STOP = "com.devbangs.orbit.STOP_LISTENING"
        private val stopped = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        /** Stop, pressed on that notice. */
        val stops: SharedFlow<Unit> = stopped

        private fun listening(c: Context, host: String, title: String): Notification {
            val stop = PendingIntent.getService(c, 1, Intent(c, LiveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return builder(c, "Listening to $host").setContentText(title.ifBlank { "Live on Orbit" }).setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .addAction(R.drawable.ic_float_pause, "Stop", stop).build()
        }

        fun stop(c: Context) {
            runCatching { c.stopService(Intent(c, LiveService::class.java)) }
        }

        fun notification(c: Context, title: String): Notification = builder(c, title).setContentText("Tap to go back to your live.").setCategory(NotificationCompat.CATEGORY_CALL).build()

        private fun builder(c: Context, title: String): NotificationCompat.Builder {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(NotificationChannel(CHANNEL, "Live", NotificationManager.IMPORTANCE_LOW))
            }
            // The launcher's own intent brings the running app forward instead of opening a second copy.
            val open = c.packageManager.getLaunchIntentForPackage(c.packageName)
                ?.let { PendingIntent.getActivity(c, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
            return NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_orbit)
                .setContentTitle(title)
                .setContentIntent(open)
                .setOngoing(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
    }
}

/**
 * Remembers which live this phone is hosting until the server confirms it ended. If the host ended it without a signal,
 * the next start tells the server. If the app crashed or was swiped away, the next start offers the way back in, with
 * what was on the live. Nobody has to answer: the server closes a live two minutes after it last heard from its host.
 */
internal object LiveHosting {
    private const val KEY = "hosting"
    private const val ENDING = "hosting_ending"
    private const val TOOLS = "hosting_tools"
    private fun prefs(c: Context) = c.getSharedPreferences("orbit_live", Context.MODE_PRIVATE)

    fun mark(c: Context, streamId: String) { prefs(c).edit().putString(KEY, streamId).remove(ENDING).commit() }

    /** The host said it is over. From here on it is only about telling the server. */
    fun ending(c: Context, streamId: String) { if (leftover(c) == streamId) prefs(c).edit().putBoolean(ENDING, true).commit() }

    /** What the host has put on the live, so that it is still there after a restart. */
    fun keep(c: Context, streamId: String, tools: LiveToolState) {
        val now = System.currentTimeMillis()
        prefs(c).edit().putString(TOOLS, org.json.JSONObject().put("id", streamId).put("at", now).put("tools", LiveToolLogic.encodeTools(tools, now)).toString()).apply()
    }

    fun tools(c: Context, streamId: String): LiveToolState? = prefs(c).getString(TOOLS, null)?.let { unpack(it, streamId) }

    /** A timer is kept as the time that was left, so it is read as of the moment it was written down. */
    fun unpack(text: String, streamId: String): LiveToolState? = runCatching {
        val o = org.json.JSONObject(text)
        if (o.optString("id") != streamId) null else (LiveToolLogic.decode(o.getString("tools"), o.getLong("at")) as? LiveSignal.Tools)?.state
    }.getOrNull()

    /** A live this phone was hosting that is still on. Null when there is none, or no signal to find out with. */
    suspend fun leftBehind(c: Context): LiveStream? {
        val id = leftover(c) ?: return null
        if (prefs(c).getBoolean(ENDING, false)) { endLeftover(c); return null }
        val live = LiveRepository.fetchStream(c, id) ?: return null
        if (!live.live || live.hostId != Session.userId(c)) { clear(c, id); return null }
        return live
    }

    fun leftover(c: Context): String? = prefs(c).getString(KEY, null)

    fun clear(c: Context, streamId: String) {
        if (leftover(c) == streamId) prefs(c).edit().remove(KEY).remove(ENDING).remove(TOOLS).commit()
    }

    /** True when nothing is left to end. */
    suspend fun endLeftover(c: Context): Boolean {
        val id = leftover(c) ?: return true
        if (!LiveRepository.confirmEnded(c, id)) return false
        clear(c, id)
        return true
    }
}
