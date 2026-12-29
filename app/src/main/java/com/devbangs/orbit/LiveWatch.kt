package com.devbangs.orbit

import android.content.Context
import android.view.View
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.video.VideoSinkVisibility
import io.livekit.android.room.track.video.ViewVisibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Watching a live your own way: how much picture, how much data, which comments. And telling the host something without
// a word in the chat. The rules are in docs/LIVE.md, "Watching your way" and "Quiet feedback".

/** What is on the screen. A small window isn't here: that is Android's own, and Full is what comes back from it. */
internal enum class LiveWatchMode { Full, Clean, Listen }

internal enum class LiveData(val label: String) { Auto("Auto"), Light("Light"), SoundOnly("Sound only") }

internal enum class LiveFrom(val label: String) { Everyone("Everyone"), Followed("Followed"), Friends("Friends"), Off("Off") }

internal enum class LiveTextSize(val label: String, val sp: Int) { Small("Small", 13), Medium("Medium", 14), Large("Large", 17) }

/** Four things people can tell the host quietly. In the order the host hears of them: what can be fixed comes first. */
enum class LiveNudge(val wire: String, val label: String) {
    Again("again", "Say it again"), Slower("slower", "Slower"), Closer("closer", "Show it closer"), Loving("loving", "Loving this");

    companion object { fun parse(raw: String?): LiveNudge? = entries.firstOrNull { it.wire == raw } }
}

/** What someone chose for watching. Kept on this phone, and the same in every live. */
internal data class LiveChoices(val data: LiveData = LiveData.Auto, val from: LiveFrom = LiveFrom.Everyone, val size: LiveTextSize = LiveTextSize.Medium, val leaveSmall: Boolean = false) {
    fun save(c: Context) = prefs(c).edit().putString("watch_data", data.name).putString("watch_from", from.name).putString("watch_size", size.name).putBoolean("watch_small", leaveSmall).apply()

    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("orbit_live", Context.MODE_PRIVATE)
        private inline fun <reified T : Enum<T>> one(raw: String?, normal: T): T = enumValues<T>().firstOrNull { it.name == raw } ?: normal
        fun read(c: Context): LiveChoices = prefs(c).let { p ->
            LiveChoices(one(p.getString("watch_data", null), LiveData.Auto), one(p.getString("watch_from", null), LiveFrom.Everyone), one(p.getString("watch_size", null), LiveTextSize.Medium), p.getBoolean("watch_small", false))
        }
    }
}

internal object LiveWatchLogic {
    /** How long one press counts, on the server and on the button. */
    const val NUDGE_MS = 120_000L
    /** A look at another app for a moment shouldn't cost a new connection. It is silent from the first moment. */
    const val AWAY_MS = 20_000L
    /** What Opus and the packets around it take. */
    private const val SOUND_KBPS = 48 + 24

    /**
     * The longest side of the picture to ask for, or null for as large as it is drawn. The host sends three sizes, and
     * the streaming server picks the one that fits. On a connection people pay for, Auto stops at 720p.
     */
    fun cap(data: LiveData, metered: Boolean, saving: Boolean): Int? = when {
        data != LiveData.Auto || saving -> 640
        metered -> 1280
        else -> null
    }

    /** What an hour takes at most, with one person on stage. */
    fun perHour(cap: Int?): String = said(when (cap) { null -> 3_000; 640 -> 450; else -> 1_700 } * 105 / 100 + SOUND_KBPS)
    fun soundPerHour(): String = said(SOUND_KBPS)
    private fun said(kbps: Int): String {
        val mb = kbps * 3600L / 8 / 1000
        return if (mb >= 1000) "%.1f GB".format(java.util.Locale.US, mb / 1000.0) else "${(mb + 5) / 10 * 10} MB"
    }

    /** The host is always heard, and so are your own words. */
    fun heard(m: LiveMessage, from: LiveFrom, me: String?, host: String, following: Set<String>, friends: Set<String>, hidden: Set<String>): Boolean {
        val who = m.authorHandle.lowercase()
        if (m.userId == me || m.userId == host) return from != LiveFrom.Off
        if (who in hidden) return false
        return when (from) { LiveFrom.Everyone -> true; LiveFrom.Followed -> who in following || who in friends; LiveFrom.Friends -> who in friends; LiveFrom.Off -> false }
    }

    /** What the host is told. [count] is 0 for one or two people: the exact number would say who it was. */
    fun told(what: LiveNudge, count: Int): String {
        val who = if (count == 0) "Someone watching" else "$count people"; val one = count == 0
        return when (what) {
            LiveNudge.Again -> "$who ${if (one) "wants" else "want"} you to say it again"
            LiveNudge.Slower -> "$who ${if (one) "wants" else "want"} you to go slower"
            LiveNudge.Closer -> "$who ${if (one) "wants" else "want"} to see it closer"
            LiveNudge.Loving -> "$who ${if (one) "is" else "are"} loving this"
        }
    }

    /** What to do something about first. Praise only when nobody needs anything. */
    fun first(nudges: Map<LiveNudge, Int>): LiveNudge? = LiveNudge.entries.firstOrNull { it in nudges }

    /** What the people who asked are told when the host has heard it. */
    fun answered(what: LiveNudge, host: String): String? = when (what) {
        LiveNudge.Again -> "$host is saying it again"
        LiveNudge.Slower -> "$host is slowing down"
        LiveNudge.Closer -> "$host is showing it closer"
        LiveNudge.Loving -> null
    }

    fun parse(o: JSONObject?): Map<LiveNudge, Int>? = o?.let { all -> LiveNudge.entries.filter { all.has(it.wire) }.associateWith { all.optInt(it.wire) } }

    /** Whether the live stays connected. A host and their guests leave Orbit to play, and people listen with the phone locked. */
    fun staysOn(onScreen: Boolean, onStage: Boolean, mode: LiveWatchMode): Boolean = onScreen || onStage || mode == LiveWatchMode.Listen
}

internal object LiveWatchApi {
    /** Null when it worked. */
    suspend fun nudge(c: Context, stream: String, what: LiveNudge, on: Boolean): String? = act(c, "live_nudge", JSONObject().put("p_stream", stream).put("p_what", what.wire).put("p_on", on))
    /** The host heard it. */
    suspend fun heard(c: Context, stream: String, what: LiveNudge): String? = act(c, "live_heard", JSONObject().put("p_stream", stream).put("p_what", what.wire))
    private suspend fun act(c: Context, name: String, body: JSONObject): String? = withContext(Dispatchers.IO) { TrustApi.problem(LiveRepository.authed(c, name, body)) }
}

/**
 * How large a picture this phone asks for. It says what is drawn, so nothing is received that nobody sees, but never
 * more than [cap]: that is what Light is.
 */
internal class LiveSight(view: View, private var cap: Int?) : VideoSinkVisibility() {
    private val drawn = ViewVisibility(view).also { it.addObserver { _, _ -> notifyChanged() } }

    fun limit(to: Int?) {
        if (to == cap) return
        cap = to
        notifyChanged()
    }

    override fun isVisible(): Boolean = drawn.isVisible()
    override fun size(): Track.Dimensions = drawn.size().let { d -> within(d.width, d.height, cap).let { (w, h) -> Track.Dimensions(w, h) } }
    override fun close() { super.close(); drawn.close() }

    companion object {
        fun within(width: Int, height: Int, cap: Int?): Pair<Int, Int> {
            val long = maxOf(width, height)
            return if (cap == null || long <= cap) width to height else (width * cap / long).coerceAtLeast(1) to (height * cap / long).coerceAtLeast(1)
        }
    }
}
