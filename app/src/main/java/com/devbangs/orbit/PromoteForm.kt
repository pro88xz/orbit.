package com.devbangs.orbit

/** What a promotion asks for. Each one is something the server really sets and counts. */
internal enum class PromoteGoal(val chip: String, val title: String, val desc: String, val launch: LaunchGoal) {
    Views("More views", "More video views", "Your video goes to people who haven't met it yet.", LaunchGoal.Views),
    Visits("Profile visits", "More profile visits", "People get a button that opens your profile.", LaunchGoal.Visits),
    Follows("Followers", "More followers", "People get a Follow button on the video.", LaunchGoal.Follows)
}

internal object PromoteForm {
    /** The server lets this many of one person's videos be out at once. */
    const val TOGETHER = 2

    fun videosWord(n: Int) = if (n == 1) "1 video" else "$n videos"

    /** How many more can be chosen now. */
    fun free(out: Int) = (TOGETHER - out).coerceAtLeast(0)

    /** Chosen and let go again with a tap. Past the most, the one chosen first gives way, so a tap always does something. */
    fun toggle(chosen: List<String>, key: String, most: Int): List<String> = if (key in chosen) chosen - key else (chosen + key).takeLast(most.coerceAtLeast(1))

    /** What stops these from going out, in the words people read. Null when nothing does, or when it isn't known yet. */
    fun stop(rooms: List<LaunchRoom>): String? =
        rooms.firstNotNullOfOrNull { LaunchWords.blocked(it.blocked) } ?: if (rooms.any { it.busy >= TOGETHER }) "Two of your videos are already out. Wait for one to finish." else null

    /**
     * The server counts for each video the people who came to Discover and haven't met it. The smallest of the counts is
     * said, because the same people can be in both.
     */
    fun people(rooms: List<LaunchRoom>, days: Int, everywhere: Boolean): Int = rooms.minOfOrNull { it.count(days, everywhere) } ?: 0

    fun counted(n: Int, days: Int, videos: Int): String = LaunchWords.reach(n, days).let { if (n > 1 && videos > 1) "people could see each of them" else it }

    fun status(l: Launch) = when (l.state) {
        LaunchState.Check -> "In review"
        LaunchState.Run -> "Active"
        LaunchState.Done -> "Completed"
        LaunchState.Refused -> "Not promoted"
        LaunchState.Stopped -> "Stopped"
    }

    /** Everything that was counted, over all promotions. [daily] is by the day a promotion was on, not by date. */
    data class Dash(val people: Int, val visits: Int, val follows: Int, val likes: Int, val daily: List<Int>)

    fun dashboard(launches: List<Launch>) = Dash(
        launches.sumOf { it.people }, launches.sumOf { it.visits }, launches.sumOf { it.follows }, launches.sumOf { it.likes },
        List(7) { i -> launches.sumOf { it.byDay.getOrElse(i) { 0 } } }
    )
}
