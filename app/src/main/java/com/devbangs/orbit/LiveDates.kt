package com.devbangs.orbit

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Lives that are planned, and being told when they start. The rules are in docs/LIVE.md, "Planned lives".

/** [asked] is how many people want to be told. Only the host is sent that, and nobody is sent who. */
internal data class LiveDate(
    val id: String, val hostId: String, val host: String, val title: String, val topic: String, val visibility: String, val at: Long,
    val mine: Boolean = false, val reminded: Boolean = false, val asked: Int? = null
)

internal object LiveDateLogic {
    private const val MINUTE = 60_000L
    const val DAYS = 14
    /** The server says no to anything sooner than five minutes. */
    const val SOONEST = 10 * MINUTE

    /** Null when it isn't an answer. No connection must not look like nothing being planned. */
    fun parse(text: String): List<LiveDate>? = runCatching {
        val all = JSONArray(text)
        List(all.length()) { all.getJSONObject(it) }.map { o ->
            LiveDate(
                o.getString("id"), o.getString("host_id"), o.optString("host_handle"), o.getString("title"), o.optString("topic", "General"), o.optString("visibility", "public"),
                LiveLogic.parseTimeMs(o.getString("starts_at")), o.optBoolean("mine"), o.optBoolean("reminded"), if (o.isNull("asked")) null else o.optInt("asked")
            )
        }
    }.getOrNull()

    private fun day(ms: Long, zone: TimeZone, plus: Int = 0): Calendar = Calendar.getInstance(zone).apply {
        timeInMillis = ms; add(Calendar.DAY_OF_YEAR, plus)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    private fun on(start: Calendar, hour: Int, minute: Int = 0): Long = (start.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) }.timeInMillis
    private fun words(ms: Long, pattern: String, zone: TimeZone) = SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = zone }.format(Date(ms))

    fun time(at: Long, zone: TimeZone, h24: Boolean): String = words(at, if (h24) "HH:mm" else "h:mm a", zone)

    /** "Today", "Tomorrow", "Saturday" within a week, then "Sat 17 Jan". */
    fun dayName(at: Long, now: Long, zone: TimeZone, short: Boolean = false): String {
        val away = (0..7).firstOrNull { val s = day(now, zone, it).timeInMillis; at >= s && at < day(now, zone, it + 1).timeInMillis }
        return when {
            away == 0 -> "Today"
            away == 1 -> "Tomorrow"
            away != null && away < 7 && !short -> words(at, "EEEE", zone)
            else -> words(at, if (short) "EEE d" else "EEE d MMM", zone)
        }
    }

    /** A host can be late. After an hour the server takes the plan away. */
    fun label(at: Long, now: Long, zone: TimeZone, h24: Boolean): String = if (at <= now) "Starting any moment" else "${dayName(at, now, zone)}, ${time(at, zone, h24)}"

    /** Three good times to pick with one tap: this evening, tomorrow after work, and the weekend. */
    fun suggestions(now: Long, zone: TimeZone): List<Long> {
        val weekend = (2..8).firstOrNull { day(now, zone, it).get(Calendar.DAY_OF_WEEK) in setOf(Calendar.SATURDAY, Calendar.SUNDAY) } ?: 2
        return listOf(on(day(now, zone), 20), on(day(now, zone, 1), 18), on(day(now, zone, weekend), 16), on(day(now, zone, weekend + 1), 16)).filter { it >= now + 30 * MINUTE }.take(3)
    }

    /** The start of each day that can be picked. */
    fun days(now: Long, zone: TimeZone): List<Long> = (0 until DAYS).map { day(now, zone, it).timeInMillis }.filter { times(it, now, zone).isNotEmpty() }
    /** Every half hour of the day that starts at [start], without what is over or too soon. */
    fun times(start: Long, now: Long, zone: TimeZone): List<Long> = day(start, zone).let { d -> (0 until 48).map { on(d, it / 2, it % 2 * 30) }.distinct().filter { it >= now + SOONEST } }
    fun startOf(at: Long, zone: TimeZone): Long = day(at, zone).timeInMillis

    /** The same time of day on another day, or the first one there still is. */
    fun moved(at: Long, to: Long, now: Long, zone: TimeZone): Long {
        val old = Calendar.getInstance(zone).apply { timeInMillis = at }
        return on(day(to, zone), old.get(Calendar.HOUR_OF_DAY), old.get(Calendar.MINUTE)).takeIf { it >= now + SOONEST } ?: times(to, now, zone).first()
    }

    fun asked(n: Int): String = when (n) { 0 -> "Nobody has asked to be told yet"; 1 -> "1 person wants to be told"; else -> "$n people want to be told" }
}

/** What is planned, for the live list, the setup and the end of a live. */
internal class LiveDates(private val context: Context, private val scope: CoroutineScope) {
    /** Null until the server has answered once. */
    var list by mutableStateOf<List<LiveDate>?>(null)
    var failed by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    val mine: LiveDate? get() = list?.firstOrNull { it.mine }

    suspend fun load() {
        val got = LiveRepository.anyone(context, "live_dates_near", JSONObject()).let { if (it.first in 200..299) LiveDateLogic.parse(it.second) else null }
        // A weak signal keeps what was there.
        if (got != null) { list = got; LiveReminded.keep(context, got) }
        failed = got == null
    }

    /** [after] runs once the server has said yes. */
    private fun act(name: String, body: JSONObject, after: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val problem = withContext(Dispatchers.IO) { TrustApi.problem(LiveRepository.authed(context, name, body)) }
            if (problem == null) after() else Notice.show(problem)
            load(); busy = false
        }
    }

    fun set(title: String, topic: String, visibility: String, at: Long, after: () -> Unit) =
        act("live_date_set", JSONObject().put("p_title", title.trim()).put("p_topic", topic).put("p_visibility", visibility).put("p_at", LiveLogic.utcIso(at)), after)

    fun drop(after: () -> Unit) = act("live_date_drop", JSONObject(), after)

    fun remind(d: LiveDate, on: Boolean, after: () -> Unit) = act("live_remind", JSONObject().put("p_date", d.id).put("p_on", on), after)
}

/**
 * Whose planned lives this phone's owner asked about, and for when, so that Orbit also says so while it is open. The same
 * person going live days before isn't what they asked for.
 */
internal object LiveReminded {
    private const val KEY = "live_reminded"
    private const val EARLY = 30 * 60_000L
    private fun prefs(c: Context) = c.getSharedPreferences("orbit_live", Context.MODE_PRIVATE)
    private fun all(c: Context): Map<String, Long> = prefs(c).getStringSet(KEY, emptySet()).orEmpty().associate { it.substringBefore('|') to (it.substringAfter('|').toLongOrNull() ?: 0L) }
    private fun save(c: Context, all: Map<String, Long>) = prefs(c).edit().putStringSet(KEY, all.map { "${it.key}|${it.value}" }.toSet()).apply()
    /** What the server says counts, also when the host has moved it. */
    fun keep(c: Context, dates: List<LiveDate>, now: Long = System.currentTimeMillis()) = save(c, all(c).filterValues { it <= now } + dates.filter { it.reminded }.associate { it.host.lowercase() to it.at })
    fun due(c: Context, host: String, now: Long = System.currentTimeMillis()): Boolean = all(c)[host.lowercase()]?.let { now >= it - EARLY } == true
    fun told(c: Context, host: String) = save(c, all(c) - host.lowercase())
}

/** A time as this phone writes it. */
internal fun liveDateLabel(c: Context, at: Long, now: Long = System.currentTimeMillis()): String = LiveDateLogic.label(at, now, TimeZone.getDefault(), DateFormat.is24HourFormat(c))
