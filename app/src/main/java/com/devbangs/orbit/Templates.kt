package com.devbangs.orbit

import kotlin.math.roundToLong

/**
 * One piece of text in a template. [words] are ready to post as they are. [ask] says what to write, and is left out of
 * the video when nobody does. [from] and [to] are shares of the part of the video that is kept.
 */
internal class Slot(
    val from: Float, val to: Float, val words: String = "", val ask: String = "",
    val card: TextCard = TextCard.Light, val x: Float = 0.5f, val y: Float = 0.2f, val size: Float = 0.085f
)

/**
 * Orbit's own ready-made mixes of a look, words and timing. A few that people here would use, never a wall of them.
 * Everything a template puts on a video can be changed or taken off afterwards. [id] is saved in drafts.
 */
internal enum class Template(val id: String, val label: String, val look: Look, val strength: Float, val slots: List<Slot>) {
    Story("story", "Story", Look.Film, 0.8f, listOf(
        Slot(0f, 0.3f, ask = "Name your story"),
        Slot(0.42f, 0.68f, ask = "The turning point", card = TextCard.Plain),
        Slot(0.8f, 1f, ask = "How it ended", card = TextCard.Plain)
    )),
    Steps("steps", "Steps", Look.Bright, 0.7f, listOf(
        Slot(0f, 0.19f, ask = "What you're making", size = 0.09f),
        Slot(0.19f, 0.46f, ask = "Step one", card = TextCard.Dark, size = 0.075f),
        Slot(0.46f, 0.73f, ask = "Step two", card = TextCard.Dark, size = 0.075f),
        Slot(0.73f, 1f, ask = "Step three", card = TextCard.Dark, size = 0.075f)
    )),
    Before("before", "Before, after", Look.Original, 1f, listOf(
        Slot(0f, 0.5f, words = "Before", card = TextCard.Dark, size = 0.1f),
        Slot(0.5f, 1f, words = "After", size = 0.1f)
    )),
    TopThree("top3", "Top three", Look.Punch, 0.5f, listOf(
        Slot(0f, 0.16f, ask = "Top three what?", size = 0.09f),
        Slot(0.16f, 0.44f, words = "Number 3", card = TextCard.Plain, size = 0.1f),
        Slot(0.44f, 0.72f, words = "Number 2", card = TextCard.Plain, size = 0.1f),
        Slot(0.72f, 1f, words = "Number 1", card = TextCard.Light, size = 0.12f)
    )),
    ForSale("sale", "For sale", Look.Warm, 0.5f, listOf(
        Slot(0f, 1f, ask = "What you're selling", y = 0.165f),
        Slot(0.25f, 1f, ask = "Price", card = TextCard.Dark, y = 0.28f, size = 0.075f),
        Slot(0.65f, 1f, words = "Message me to order", card = TextCard.Plain, y = 0.36f, size = 0.065f)
    )),
    MyDay("day", "My day", Look.Fade, 0.8f, listOf(
        Slot(0f, 0.34f, words = "Morning", card = TextCard.Plain, size = 0.12f),
        Slot(0.34f, 0.67f, words = "Afternoon", card = TextCard.Plain, size = 0.12f),
        Slot(0.67f, 1f, words = "Night", card = TextCard.Plain, size = 0.12f)
    ));

    /** Its words, set out over the part of the video that is kept. */
    fun items(startMs: Long, keptMs: Long): List<TextItem> = slots.mapIndexed { i, s ->
        TextItem(
            "$MARK$id-$i", s.words, s.card, s.x, s.y, s.size,
            fromMs = if (s.from <= 0f) 0L else startMs + (keptMs * s.from).roundToLong(),
            toMs = if (s.to >= 1f) 0L else startMs + (keptMs * s.to).roundToLong(), ask = s.ask
        )
    }

    companion object {
        const val MARK = "template-"
        fun of(item: TextItem): Template? = entries.firstOrNull { item.id.startsWith("$MARK${it.id}-") }
    }
}

/** The template in use, if any of its words are still there. */
internal val VideoEdit.template: Template? get() = texts.firstNotNullOfOrNull { Template.of(it) }

/**
 * Puts a template on, or takes it off with null. Words somebody added themselves stay. What they wrote into the last
 * template moves over to the new one, in order, so trying a few costs no typing.
 */
internal fun VideoEdit.with(next: Template?, lengthMs: Long): VideoEdit {
    val last = template
    val own = texts.filter { Template.of(it) == null }
    val typed = ArrayDeque(texts.filter { it.ask.isNotEmpty() && Template.of(it) != null && it.text.isNotBlank() }.map { it.text })
    // A look somebody chose over the template's own is theirs to keep.
    val lookIsTheirs = last != null && look != last.look
    if (next == null) return copy(texts = own, look = if (last == null || lookIsTheirs) look else Look.Original, strength = if (last == null || lookIsTheirs) strength else 1f)
    val items = next.items(startMs, keptMs(lengthMs)).map { if (it.ask.isNotEmpty() && typed.isNotEmpty()) it.copy(text = typed.removeFirst()) else it }
    return copy(texts = items + own, look = if (lookIsTheirs) look else next.look, strength = if (lookIsTheirs) strength else next.strength)
}

/** After a trim, a template spreads over what is kept now. Words people timed themselves stay with their moment in the video. */
internal fun VideoEdit.retimed(before: VideoEdit, lengthMs: Long): VideoEdit {
    if (startMs == before.startMs && endMs == before.endMs) return this
    val was = before.keptMs(lengthMs); val now = keptMs(lengthMs)
    if (was <= 0 || now <= 0) return this
    fun moved(ms: Long): Long = if (ms <= 0L) 0L else startMs + ((ms - before.startMs).toDouble() / was * now).roundToLong().coerceIn(1L, now)
    return copy(texts = texts.map { if (Template.of(it) == null) it else it.copy(fromMs = moved(it.fromMs), toMs = moved(it.toMs)) })
}
