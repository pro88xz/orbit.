package com.devbangs.orbit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A colour change as three rows of four numbers: how much red, green and blue go into each output colour, and what
 * is added at the end, from 0 to 1. The preview and the finished video both use these same numbers.
 */
internal class Tint(val rows: FloatArray) {
    init { require(rows.size == 12) }

    /** This change, then [next]. */
    infix fun then(next: Tint): Tint {
        val out = FloatArray(12)
        for (r in 0..2) {
            for (c in 0..3) {
                var v = if (c == 3) next.rows[r * 4 + 3] else 0f
                for (k in 0..2) v += next.rows[r * 4 + k] * rows[k * 4 + c]
                out[r * 4 + c] = v
            }
        }
        return Tint(out)
    }

    /** From nothing at 0 to all of it at 1. */
    fun at(strength: Float): Tint {
        val s = strength.coerceIn(0f, 1f)
        return Tint(FloatArray(12) { NONE.rows[it] + (rows[it] - NONE.rows[it]) * s })
    }

    /** As Android's colour filter wants it: four rows of five, with the last column from 0 to 255. */
    fun forScreen(): FloatArray {
        val m = FloatArray(20)
        for (r in 0..2) {
            for (c in 0..2) m[r * 5 + c] = rows[r * 4 + c]
            m[r * 5 + 4] = rows[r * 4 + 3] * 255f
        }
        m[18] = 1f
        return m
    }

    /** As the video effects want it: four by four, column after column. */
    fun forVideo(): FloatArray {
        val m = FloatArray(16)
        for (r in 0..2) for (c in 0..3) m[c * 4 + r] = rows[r * 4 + c]
        m[15] = 1f
        return m
    }

    fun apply(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        fun row(i: Int) = (rows[i * 4] * r + rows[i * 4 + 1] * g + rows[i * 4 + 2] * b + rows[i * 4 + 3]).coerceIn(0f, 1f)
        return Triple(row(0), row(1), row(2))
    }

    companion object {
        val NONE = Tint(floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f))

        fun gain(r: Float, g: Float, b: Float) = Tint(floatArrayOf(r, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, b, 0f))
        fun lift(r: Float, g: Float, b: Float) = Tint(floatArrayOf(1f, 0f, 0f, r, 0f, 1f, 0f, g, 0f, 0f, 1f, b))

        /** Around the middle grey, so faces keep their brightness. */
        fun contrast(k: Float): Tint = ((1f - k) / 2f).let { o -> Tint(floatArrayOf(k, 0f, 0f, o, 0f, k, 0f, o, 0f, 0f, k, o)) }

        fun colour(s: Float): Tint {
            val r = 0.213f * (1 - s); val g = 0.715f * (1 - s); val b = 0.072f * (1 - s)
            return Tint(floatArrayOf(r + s, g, b, 0f, r, g + s, b, 0f, r, g, b + s, 0f))
        }
    }
}

/** A colour look for a whole video. [id] is saved in drafts, so it must not change. */
internal enum class Look(val id: String, val label: String, val tint: Tint) {
    Original("original", "Original", Tint.NONE),
    Bright("bright", "Bright", Tint.gain(1.10f, 1.10f, 1.10f) then Tint.lift(0.02f, 0.02f, 0.02f)),
    Warm("warm", "Warm", Tint.colour(1.06f) then Tint.gain(1.07f, 1.01f, 0.88f)),
    Cool("cool", "Cool", Tint.gain(0.93f, 1.00f, 1.09f)),
    Punch("punch", "Punch", Tint.colour(1.25f) then Tint.contrast(1.16f)),
    Fade("fade", "Fade", Tint.colour(0.84f) then Tint.contrast(0.86f) then Tint.lift(0.03f, 0.03f, 0.03f)),
    Dusk("dusk", "Dusk", Tint.colour(1.05f) then Tint.gain(1.06f, 0.93f, 1.04f) then Tint.contrast(1.05f)),
    Film("film", "Film", Tint.colour(0.90f) then Tint.contrast(1.06f) then Tint.gain(1.03f, 1.0f, 0.93f) then Tint.lift(0.01f, 0.02f, 0.02f)),
    Mono("mono", "Mono", Tint.colour(0f) then Tint.contrast(1.10f));

    companion object {
        fun of(id: String?): Look = entries.firstOrNull { it.id == id } ?: Original
    }
}

internal enum class TextCard(val id: String, val label: String) {
    Plain("plain", "Plain"), Dark("dark", "On dark"), Light("light", "On light");

    companion object {
        fun of(id: String?): TextCard = entries.firstOrNull { it.id == id } ?: Plain
    }
}

/**
 * Words on the video. Everything is a share of the picture, so it lands in the same place on every phone:
 * [x] and [y] are the middle of the text, [size] is the letter size against the width, [turn] is in degrees.
 */
internal data class TextItem(
    val id: String, val text: String, val card: TextCard = TextCard.Plain,
    val x: Float = 0.5f, val y: Float = 0.38f, val size: Float = 0.075f, val turn: Float = 0f,
    /** When it shows, counted from the start of the original. A [toMs] of 0 means up to the end. */
    val fromMs: Long = 0L, val toMs: Long = 0L,
    /** What a template suggests writing here. Only the editor shows it, never the finished video. */
    val ask: String = ""
) {
    val shown: String get() = text.ifBlank { ask }
    val timed: Boolean get() = fromMs > 0L || toMs > 0L

    /** How much of it is there at a moment, from 0 to 1. Words that come and go fade, so they don't pop. */
    fun there(ms: Long): Float {
        if (ms < fromMs || (toMs > 0L && ms >= toMs)) return 0f
        val coming = if (fromMs > 0L) (ms - fromMs + 1f) / FADE_MS else 1f
        val going = if (toMs > 0L) (toMs - ms).toFloat() / FADE_MS else 1f
        return minOf(coming, going, 1f)
    }

    fun moved(dx: Float, dy: Float, zoom: Float, spin: Float): TextItem = copy(
        x = (x + dx).coerceIn(0.05f, 0.95f), y = (y + dy).coerceIn(0.04f, 0.96f),
        size = (size * zoom).coerceIn(MIN_SIZE, MAX_SIZE), turn = turnBy(turn, spin)
    )

    companion object {
        const val MAX_LENGTH = 150
        const val MIN_SIZE = 0.035f
        const val MAX_SIZE = 0.24f
        const val FADE_MS = 160f
        fun turnBy(from: Float, by: Float): Float = ((from + by + 180f).mod(360f)) - 180f
    }
}

/**
 * A sound someone added from their phone. [file] names Orbit's own copy of it, because the address a music app hands
 * out stops working later. [fromMs] is the point in the sound where the video starts.
 *
 * A video recorded to a song is tied to it: [anchorMs] is the moment in the original video where [fromMs] was heard, so
 * trimming never pulls the two apart. [lateMs] is how much later someone moved the song by ear. [micLateMs] is how far the
 * video's own sound is behind its picture, which only matters once it is heard beside the song.
 */
internal data class AddedSound(val file: String, val name: String, val lengthMs: Long, val volume: Float = 0.5f, val fromMs: Long = 0L, val anchorMs: Long? = null, val lateMs: Long = 0L, val micLateMs: Long = 0L) {
    /** The point in the sound that goes with the first picture when the video starts at [startMs]. */
    fun startIn(startMs: Long): Long = if (anchorMs == null) fromMs else (fromMs + startMs - anchorMs - lateMs).coerceAtLeast(0L)

    fun toJson(): JSONObject = JSONObject().put("file", file).put("name", name).put("length", lengthMs).put("volume", volume.toDouble()).put("from", fromMs).put("anchor", anchorMs).put("late", lateMs).put("micLate", micLateMs)

    companion object {
        const val MOST_LATE = 250L

        /** Null for anything that doesn't name a file of Orbit's own. */
        fun fromJson(t: JSONObject?): AddedSound? = t?.takeIf { it.optString("file").isNotBlank() && '/' !in it.optString("file") && it.optLong("length") > 0 }?.let {
            AddedSound(
                it.optString("file"), it.optString("name"), it.optLong("length"), it.optDouble("volume", 0.5).toFloat().takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0.5f,
                it.optLong("from").coerceIn(0L, it.optLong("length")), if (it.isNull("anchor")) null else it.optLong("anchor", -1).takeIf { at -> at >= 0 },
                it.optLong("late").coerceIn(-MOST_LATE, MOST_LATE), it.optLong("micLate").coerceIn(0L, 200L)
            )
        }
    }
}

/** Everything someone changed about a video. The video itself is never touched until the finished one is made. */
internal data class VideoEdit(
    val look: Look = Look.Original, val strength: Float = 1f, val texts: List<TextItem> = emptyList(),
    /** What is kept, in milliseconds. An [endMs] of 0 means up to the end. */
    val startMs: Long = 0L, val endMs: Long = 0L, val sound: Boolean = true,
    /** How loud the video's own sound is, when [sound] is on, and what plays along with it. */
    val voice: Float = 1f, val track: AddedSound? = null,
    /** The moment to use as the cover, counted from the start of the original, so trimming doesn't shift it. */
    val coverMs: Long? = null,
    /** What is said, also counted from the start of the original. People can switch it off, so it is never drawn into the video. */
    val captions: List<CaptionLine> = emptyList(),
    /** The video matched to the beat of [track], when someone asked for that. */
    val sync: Synced? = null
) {
    /** How time runs in the finished video. Null when it runs as it was filmed. */
    val bend: Bend? get() = sync?.takeIf { it.fits(this) }?.bend
    /** The sound that is really played: a synced video uses an exact copy of its part of the song. */
    val heard: AddedSound? get() = track?.let { t -> bend?.let { sync!!.song.copy(volume = t.volume, fromMs = it.songFromMs) } ?: t }
    /** A moment of the original, counted from the start of the finished video. */
    fun inPost(ms: Long): Long = (ms - startMs).let { bend?.shownAt(it) ?: it }
    /** How long the finished video is. */
    fun postMs(durationMs: Long): Long = bend?.lengthMs ?: keptMs(durationMs)

    /** What the file itself is made from. A cover and captions go beside the video and change nothing in it. */
    val forFile: VideoEdit get() = if (coverMs == null && captions.isEmpty() && said.size == texts.size) this else copy(coverMs = null, captions = emptyList(), texts = said)
    /** The words that will be in the video. A template's empty places are not. */
    val said: List<TextItem> get() = texts.filter { it.text.isNotBlank() }
    /** Nothing here that anyone would miss. */
    val blank: Boolean get() = untouched && texts.isEmpty() && coverMs == null && captions.isEmpty()

    /** The cover, counted from the start of what is posted. Null when none was chosen, or when it was trimmed away. */
    fun coverInPost(durationMs: Long): Int? = coverMs?.takeIf { it - startMs in 0 until keptMs(durationMs) }?.let { inPost(it).toInt() }

    /** Before this there was no song yet, only someone waiting for it. */
    val floorMs: Long get() = track?.anchorMs ?: 0L

    val voiceVolume: Float get() = if (sound) voice else 0f
    val tint: Tint get() = if (look == Look.Original) Tint.NONE else look.tint.at(strength)
    val untouched: Boolean get() = (look == Look.Original || strength <= 0f) && said.isEmpty() && startMs <= 0L && endMs <= 0L && sound && voice >= 1f && track == null

    fun keptMs(durationMs: Long): Long = ((if (endMs > 0L) minOf(endMs, durationMs) else durationMs) - startMs).coerceAtLeast(0L)

    fun encode(): String = JSONObject()
        .put("look", look.id).put("strength", strength.toDouble()).put("start", startMs).put("end", endMs).put("sound", sound).put("voice", voice.toDouble())
        .put("cover", coverMs).put("captions", Captions.toJson(captions)).put("track", track?.toJson()).put("sync", sync?.toJson())
        .put("texts", JSONArray().also { all ->
            texts.forEach { t ->
                all.put(
                    JSONObject().put("id", t.id).put("text", t.text).put("card", t.card.id).put("x", t.x.toDouble())
                        .put("y", t.y.toDouble()).put("size", t.size.toDouble()).put("turn", t.turn.toDouble())
                        .put("from", t.fromMs).put("to", t.toMs).put("ask", t.ask)
                )
            }
        }).toString()

    companion object {
        /** A draft from an older Orbit, or a damaged one, opens as a video with no changes. */
        fun decode(raw: String?): VideoEdit = runCatching {
            val o = JSONObject(raw.orEmpty())
            fun JSONObject.share(name: String, normal: Float) = optDouble(name, normal.toDouble()).toFloat().takeIf { it.isFinite() } ?: normal
            val all = o.optJSONArray("texts") ?: JSONArray()
            VideoEdit(
                look = Look.of(o.optString("look")), strength = o.share("strength", 1f).coerceIn(0f, 1f),
                texts = (0 until all.length()).mapNotNull { all.optJSONObject(it) }.filter { it.optString("text").isNotBlank() || it.optString("ask").isNotBlank() }.map { t ->
                    TextItem(
                        t.optString("id"), t.optString("text").take(TextItem.MAX_LENGTH), TextCard.of(t.optString("card")),
                        t.share("x", 0.5f).coerceIn(0f, 1f), t.share("y", 0.38f).coerceIn(0f, 1f),
                        t.share("size", 0.075f).coerceIn(TextItem.MIN_SIZE, TextItem.MAX_SIZE), t.share("turn", 0f),
                        t.optLong("from").coerceAtLeast(0L), t.optLong("to").coerceAtLeast(0L), t.optString("ask").take(TextItem.MAX_LENGTH)
                    )
                },
                startMs = o.optLong("start").coerceAtLeast(0L), endMs = o.optLong("end").coerceAtLeast(0L), sound = o.optBoolean("sound", true),
                captions = Captions.fromJson(o.optJSONArray("captions")),
                coverMs = if (o.isNull("cover")) null else o.optLong("cover", -1).takeIf { it >= 0 },
                voice = o.share("voice", 1f).coerceIn(0f, 1f),
                track = AddedSound.fromJson(o.optJSONObject("track")), sync = Synced.fromJson(o.optJSONObject("sync"))
            )
        }.getOrDefault(VideoEdit())
    }
}

/** What a video is, as it is seen: a phone held upright is taller than wide, however the file stores it. */
internal data class VideoFacts(val width: Int, val height: Int, val durationMs: Long, val bytes: Long) {
    val aspect: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 9f / 16f
}

/** How the finished video is written. */
internal data class MakePlan(val width: Int, val height: Int, val bitrate: Int)

internal object MakeRules {
    /** Photos barely change from one frame to the next, so they need little. Ten of them for ten seconds each still fit in what Orbit takes. */
    fun photoPlan(totalMs: Long, most: Int): MakePlan {
        val rate = minOf(if (most >= 1080) 8_000_000L else 4_000_000L, 300_000_000_000L / totalMs.coerceAtLeast(1000)).toInt()
        return if (most >= 1080) MakePlan(1080, 1920, rate) else MakePlan(720, 1280, rate)
    }

    /** Orbit takes 50 MB. This leaves room for sound and for encoders that run over what they were asked. */
    const val TARGET_BYTES = 43L * 1024 * 1024
    const val LONGEST_MS = 600_000L
    const val SHORTEST_MS = 1_000L

    /** Cleaning grain takes about as long as the video, so only short ones wait for it. */
    const val CLEAN_UP_TO_MS = 65_000L

    /** An untouched video that already fits goes up exactly as it is, with nothing lost. */
    fun mustMake(edit: VideoEdit, facts: VideoFacts): Boolean =
        !edit.untouched || facts.bytes > SupabaseApi.MAX_VIDEO_BYTES || facts.durationMs > LONGEST_MS

    /** Never larger than the original, and never so large for its length that the picture would fall apart. */
    fun plan(facts: VideoFacts, keptMs: Long, most: Int = 1080): MakePlan {
        val seconds = (keptMs.coerceIn(SHORTEST_MS, LONGEST_MS)) / 1000.0
        val room = (TARGET_BYTES * 8 / seconds - 160_000).coerceAtLeast(350_000.0)
        val fits = when { room >= 3_500_000 -> 1080; room >= 1_300_000 -> 720; else -> 540 }
        val short = minOf(facts.width, facts.height).coerceAtLeast(2)
        val target = minOf(short, fits, most)
        val k = target.toDouble() / short
        fun even(v: Int) = ((v * k / 2).roundToInt() * 2).coerceAtLeast(2)
        val w = even(facts.width); val h = even(facts.height)
        // About 10 Mbit for 1080 by 1920, and in step with the size below that.
        val wanted = 10_000_000.0 * sqrt(w.toDouble() * h / (1080.0 * 1920.0)).let { it * it * 0.75 + it * 0.25 }
        // Writing it far bigger than it came adds megabytes and no detail.
        val came = if (facts.bytes > 0 && facts.durationMs > 0) facts.bytes * 8000.0 / facts.durationMs else Double.MAX_VALUE
        return MakePlan(w, h, minOf(wanted, room, maxOf(came * 2, 1_500_000.0)).toInt())
    }
}

/** The part of the picture the feed puts its own things over: the name and caption, and the buttons on the right. */
internal object FeedCover {
    const val BOTTOM = 0.78f
    const val RIGHT = 0.82f
    const val BUTTONS_FROM = 0.42f

    /** Whether any part of something with these edges is covered. */
    fun hides(right: Float, bottom: Float): Boolean = bottom > BOTTOM || (right > RIGHT && bottom > BUTTONS_FROM)
}

/** Keeps the two ends of a trim apart, inside the video, and no longer than Orbit takes. Moves the end that was dragged. */
internal fun trimTo(startMs: Long, endMs: Long, durationMs: Long, movedStart: Boolean): Pair<Long, Long> {
    val shortest = minOf(MakeRules.SHORTEST_MS, durationMs)
    return if (movedStart) {
        val s = startMs.coerceIn(0L, (endMs - shortest).coerceAtLeast(0L))
        s to minOf(endMs, s + MakeRules.LONGEST_MS)
    } else {
        val e = endMs.coerceIn(minOf(startMs + shortest, durationMs), durationMs)
        maxOf(startMs, e - MakeRules.LONGEST_MS) to e
    }
}

/** Where an added sound should be when the video is at [videoMs], or null when it should be quiet. */
internal fun AddedSound.at(videoMs: Long, startMs: Long): Long? = (startIn(startMs) + videoMs - startMs).takeIf { videoMs >= startMs && it < lengthMs }

/** Words posted on their own, as a short video. */
internal data class TextPost(val text: String = "", val card: TextCard = TextCard.Dark) {
    /** Long enough to read twice over for something short, and never a wait. */
    val seconds: Int get() = ceil(2.0 + text.length / 13.0).toInt().coerceIn(5, 20)

    fun encode(): String = JSONObject().put("text", text).put("card", card.id).toString()

    companion object {
        const val MAX_LENGTH = 280
        fun decode(raw: String?): TextPost? = runCatching {
            val o = JSONObject(raw.orEmpty())
            o.optString("text").take(MAX_LENGTH).takeIf { it.isNotBlank() }?.let { TextPost(it, if (TextCard.of(o.optString("card")) == TextCard.Light) TextCard.Light else TextCard.Dark) }
        }.getOrNull()
    }
}
