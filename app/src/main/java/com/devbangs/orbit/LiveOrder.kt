package com.devbangs.orbit

/** What decides which live comes next: who somebody follows, and what they chose in Discover. */
internal data class LiveTaste(val follows: Set<String> = emptySet(), val choices: DiscoverChoices = DiscoverChoices())

/** The live a swipe up leads to, and how to get there without one. */
internal class LiveUpNext(val stream: LiveStream, val why: String, val go: () -> Unit)

/** The live after this one, and why it is that one. The rules are in docs/LIVE.md, "The next live". */
internal object LiveOrder {
    /** Only some kinds of live are also topics in Discover. */
    private fun topic(s: LiveStream): Topic? = Topic.entries.firstOrNull { it.label.equals(s.topic, ignoreCase = true) }
    private fun follows(s: LiveStream, t: LiveTaste) = t.follows.any { it.equals(s.hostHandle, ignoreCase = true) }
    private fun alike(s: LiveStream, from: LiveStream) = s.topic.equals(from.topic, ignoreCase = true) && !s.topic.equals("General", ignoreCase = true)

    /** Never means never, also for a live. So does hiding a creator. */
    fun allows(s: LiveStream, t: LiveTaste): Boolean = t.choices.level(topic(s)) != Level.Never && s.hostHandle.lowercase() !in t.choices.creators

    private fun rank(s: LiveStream, t: LiveTaste, from: LiveStream): Int = when {
        follows(s, t) -> 3
        t.choices.level(topic(s)) == Level.More -> 2
        t.choices.level(topic(s)) == Level.Less -> -1
        alike(s, from) -> 1
        else -> 0
    }

    /** [from] is the live somebody opened themselves, which says most about what they want now. */
    fun next(lives: List<LiveStream>, t: LiveTaste, from: LiveStream): List<LiveStream> =
        lives.filter { allows(it, t) }.sortedWith(compareByDescending<LiveStream> { rank(it, t, from) }.thenByDescending { it.viewerCount })

    fun why(s: LiveStream, t: LiveTaste, from: LiveStream): String = when (rank(s, t, from)) {
        3 -> "You follow ${s.hostHandle}"
        2 -> "You asked for more ${s.topic}"
        1 -> "More ${s.topic}, like the one you opened"
        else -> if (s.viewerCount >= 10) "${LiveLogic.compactCount(s.viewerCount)} people are watching" else "Also live now"
    }
}
