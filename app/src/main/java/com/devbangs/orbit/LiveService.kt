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
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

/**
 * Keeps the camera and microphone running while someone on stage is in another app. Without it Android
 * silences both the moment a gaming host opens their game.
 */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val started = runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(this, "You're live on Orbit"), types(this))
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

        fun stop(c: Context) {
            runCatching { c.stopService(Intent(c, LiveService::class.java)) }
        }

        fun notification(c: Context, title: String): Notification {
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
                .setContentText("Tap to go back to your live.")
                .setContentIntent(open)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }
    }
}

/**
 * Remembers which live this phone is hosting until the server confirms it ended. If the app crashes, loses
 * signal or is swiped away mid-live, the next start finishes the job.
 */
internal object LiveHosting {
    private const val KEY = "hosting"
    private fun prefs(c: Context) = c.getSharedPreferences("orbit_live", Context.MODE_PRIVATE)

    fun mark(c: Context, streamId: String) { prefs(c).edit().putString(KEY, streamId).commit() }

    fun leftover(c: Context): String? = prefs(c).getString(KEY, null)

    fun clear(c: Context, streamId: String) {
        if (leftover(c) == streamId) prefs(c).edit().remove(KEY).commit()
    }

    /** True when nothing is left to end. */
    suspend fun endLeftover(c: Context): Boolean {
        val id = leftover(c) ?: return true
        if (!LiveRepository.confirmEnded(c, id)) return false
        clear(c, id)
        return true
    }
}
