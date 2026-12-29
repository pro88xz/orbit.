package com.devbangs.orbit

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tells the server how long each video held somebody and whether they sent it on, so Discover can learn without being
 * set up. The server does the learning, in `gravity_of`. Nothing is noted signed out or with Gravity off, and comments,
 * saves and likes are not sent again: the account already has them.
 */
internal object Gravity {
    /** One video since the last time this was sent. */
    data class Seen(val id: String, val ms: Long, val shared: Boolean = false, /** May be added up with everybody else's. */ val total: Boolean = false)

    private const val WAITING = "gravity_waiting"
    private const val MOST = 300
    private const val SHARED = "com.devbangs.orbit.SHARED"
    private var listening = false
    private var onShared: (String) -> Unit = {}

    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    private const val TOLD = "gravity_told"
    private const val TOLD_TOTAL = "gravity_told_total"
    private fun on(c: Context) = Auth.email(c) != null && Discover.choices.gravity && prefs(c).getBoolean(TOLD, false)

    /** Our privacy page promises to say so first. Nothing is timed until this has been on screen. */
    fun introduce(c: Context, onOpen: () -> Unit) {
        if (Auth.email(c) == null || !Discover.choices.gravity) return
        // One at a time: whoever hears the first one today hears the second the next time Orbit is opened.
        if (!prefs(c).getBoolean(TOLD, false)) {
            prefs(c).edit().putBoolean(TOLD, true).apply()
            Notice.show("Discover now learns from what you watch", "See how", onOpen)
        } else if (!prefs(c).getBoolean(TOLD_TOTAL, false)) {
            prefs(c).edit().putBoolean(TOLD_TOTAL, true).apply()
            Notice.show("How long people watch now helps good videos travel. Only totals, never who", "See how", onOpen)
        }
    }

    fun encode(all: List<Seen>): String = JSONArray().apply { all.forEach { put(JSONObject().put("id", it.id).put("ms", it.ms).put("share", it.shared).put("total", it.total)) } }.toString()

    fun decode(raw: String?): List<Seen> = runCatching {
        val all = JSONArray(raw ?: "[]")
        List(all.length()) { all.getJSONObject(it).run { Seen(getString("id"), getLong("ms"), optBoolean("share"), optBoolean("total")) } }
    }.getOrDefault(emptyList())

    /** Going back to a video adds to it. The oldest go first when a phone has been offline for long. */
    fun add(waiting: List<Seen>, one: Seen): List<Seen> {
        val had = waiting.firstOrNull { it.id == one.id }
        val sum = if (had == null) one else Seen(one.id, had.ms + one.ms, had.shared || one.shared, had.total && one.total)
        return (waiting.filter { it.id != one.id } + sum).takeLast(MOST)
    }

    @Synchronized
    fun note(c: Context, watched: Seen) {
        if (!on(c)) return
        val seen = watched.copy(total = prefs(c).getBoolean(TOLD_TOTAL, false))
        prefs(c).edit().putString(WAITING, encode(add(decode(prefs(c).getString(WAITING, null)), seen))).apply()
    }

    @Synchronized
    fun forget(c: Context) = prefs(c).edit().remove(WAITING).apply()

    /** The next person to sign in here is told too. */
    fun signedOut(c: Context) { forget(c); prefs(c).edit().remove(TOLD).remove(TOLD_TOTAL).apply() }

    @Synchronized
    private fun take(c: Context): List<Seen> {
        val all = decode(prefs(c).getString(WAITING, null))
        prefs(c).edit().putString(WAITING, encode(all.drop(100))).apply()
        return all.take(100)
    }

    /** Sends what was noticed. What couldn't be sent waits, unless the server says it never will take it. */
    suspend fun flush(c: Context) {
        if (!on(c)) return
        val batch = take(c).ifEmpty { return }
        val code = SupabaseApi.gravityLearn(c, encode(batch))
        if (code !in 200..299 && code != 400 && code != 404) batch.forEach { note(c, it) }
    }

    /**
     * Opens Android's share list. Opening it says little, so only picking someone or an app counts as sharing. Then
     * [counted] hears which video it was.
     */
    fun share(c: Context, send: Intent, title: String, postId: String?, counted: (String) -> Unit) {
        val app = c.applicationContext
        onShared = counted
        if (!listening) {
            ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) { intent.getStringExtra("id")?.let { note(context, Seen(it, 0, shared = true)); onShared(it) } }
            }, IntentFilter(SHARED), ContextCompat.RECEIVER_NOT_EXPORTED)
            listening = true
        }
        val picked = PendingIntent.getBroadcast(
            app, 0, Intent(SHARED).setPackage(app.packageName).putExtra("id", postId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        c.startActivity(Intent.createChooser(send, title, picked.intentSender).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Times the video on screen while it really plays. One still loading, or paused, isn't being watched, and a bad
 * connection must never look like somebody who isn't interested.
 */
@Composable
internal fun GravityMeter(post: () -> FeedPost?, player: () -> Player?) {
    val context = LocalContext.current
    val showing by rememberUpdatedState(post)
    val playing by rememberUpdatedState(player)
    LaunchedEffect(Unit) {
        val me = deviceHandle(context)
        // Watched here and not while composing, so it never costs a swipe anything.
        snapshotFlow { showing()?.takeIf { it.handle != me }?.id }.collectLatest { id ->
            if (id == null) return@collectLatest
            var ms = 0L
            try {
                while (true) {
                    delay(TICK)
                    if (playing()?.isPlaying == true) ms += TICK
                }
            } finally {
                // Shorter than this it was only on its way past.
                if (ms >= 500) Gravity.note(context, Gravity.Seen(id, ms))
            }
        }
    }
}

private const val TICK = 250L
