package com.devbangs.orbit

import java.net.URI
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Goals on the Create tab. The chip is the short name; the row is what the promotion asks for. */
internal enum class PromoteGoal(
    val chip: String,
    val title: String,
    val desc: String,
    val tag: String?,
    val estimateLabel: String,
    val low: Double,
    val high: Double,
    val launch: LaunchGoal,
) {
    Account("Boost account", "More video views", "Put your videos in front of more people.", null, "Video views", 240.0, 400.0, LaunchGoal.Views),
    Sales("Get sales", "More engaged visits", "Drive more quality traffic to your website.", "New", "Landing page views", 245.0 / 9.0, 1225.0 / 9.0, LaunchGoal.Visits),
    Live("Boost LIVE", "More LIVE viewers", "Bring more people into your LIVE.", null, "LIVE viewers", 100.0, 220.0, LaunchGoal.Views),
    Leads("Get leads", "More leads", "Collect interested people with a lead form.", null, "Leads", 3.0, 12.0, LaunchGoal.Follows);

    companion object { val chips = entries.map { it.chip } }
}

internal enum class PromoteDest(val label: String) {
    Bio("Your bio link"),
    Custom("Custom link"),
    Profile("Your Orbit profile"),
}

internal data class PromotePack(val name: String, val daily: Int, val days: Int) {
    val total: Int get() = daily * days
}

internal object PromoteForm {
    val ctas = listOf("Learn more", "Watch now", "Download", "Follow", "Shop now", "Sign up")
    val packs = listOf(PromotePack("Starter", 9, 1), PromotePack("Standard", 12, 3), PromotePack("Plus", 20, 7))
    val ages = listOf("18–24", "25–34", "35–44", "45–54", "55+")
    val interests = listOf("Music", "Comedy", "Dance", "Gaming", "Food", "Travel", "Fashion", "Sports")
    val locations = listOf("Everywhere", "Sierra Leone", "Nigeria", "Ghana", "United Kingdom", "United States")
    val genders = listOf("Everyone", "Women", "Men")
    const val BALANCE = 0.01
    const val BUDGET_MIN = 1.0
    const val BUDGET_MAX = 100.0
    const val DAYS_MIN = 1
    const val DAYS_MAX = 14

    fun usd(v: Double): String = "$" + String.format(Locale.US, "%.2f", v)
    fun n(v: Double): String = "%,d".format(Locale.US, v.roundToInt())
    fun daysWord(n: Int) = if (n == 1) "1 day" else "$n days"
    fun creativesWord(n: Int) = if (n == 1) "1 creative" else "$n creatives"

    fun validUrl(v: String): Boolean = runCatching {
        val u = URI(v.trim())
        val host = u.host.orEmpty()
        (u.scheme == "https" || u.scheme == "http") && host.contains('.')
    }.getOrDefault(false)

    fun daily(packMode: Boolean, packId: Int, customDaily: Double) =
        if (packMode) packs[packId.coerceIn(packs.indices)].daily.toDouble() else customDaily

    fun days(packMode: Boolean, packId: Int, customDays: Int) =
        if (packMode) packs[packId.coerceIn(packs.indices)].days else customDays

    fun subtotal(daily: Double, days: Int) = roundMoney(daily * days)
    fun deduction(subtotal: Double) = roundMoney(minOf(BALANCE, subtotal))
    fun total(subtotal: Double) = roundMoney(subtotal - deduction(subtotal))
    fun roundMoney(v: Double) = (v * 100.0).roundToInt() / 100.0

    fun estimate(goal: PromoteGoal, amount: Double, customAudience: Boolean): String {
        val f = if (customAudience) 0.85 else 1.0
        val low = max(1.0, amount * goal.low * f)
        val high = max(1.0, amount * goal.high * f)
        return n(low) + " – " + n(high)
    }

    fun budgetDraftValid(draft: String): Boolean {
        val v = draft.trim().toDoubleOrNull() ?: return false
        return v.isFinite() && v in BUDGET_MIN..BUDGET_MAX
    }

    fun parseBudget(draft: String) = roundMoney(draft.trim().toDouble())

    fun valid(
        objectiveOn: Boolean,
        selected: Int,
        dest: PromoteDest,
        url: String,
        customAudience: Boolean,
        ages: Collection<String>,
        bioLink: String,
    ): Boolean {
        if (!objectiveOn || selected <= 0) return false
        if (dest == PromoteDest.Custom && !validUrl(url)) return false
        if (dest == PromoteDest.Bio && bioLink.isBlank()) return false
        if (customAudience && ages.isEmpty()) return false
        return true
    }

    fun destinationUrl(dest: PromoteDest, bioLink: String, customUrl: String, handle: String) = when (dest) {
        PromoteDest.Bio -> bioLink
        PromoteDest.Custom -> customUrl
        PromoteDest.Profile -> if (handle.isBlank()) "@you" else "@$handle"
    }

    fun audienceText(custom: Boolean, gender: String, ages: List<String>, interests: List<String>, location: String): String {
        if (!custom) return "Default audience"
        return listOf(gender, ages.joinToString(", ").ifBlank { "Choose ages" }, interests.joinToString(", "), location)
            .filter { it.isNotBlank() }.joinToString(" · ")
    }

    fun budgetText(daily: Double, days: Int) = usd(daily) + " a day · " + daysWord(days)

    fun launchDays(days: Int) = days.coerceIn(1, 7)

    fun status(l: Launch) = when (l.state) {
        LaunchState.Check -> "In review"
        LaunchState.Run -> "Active"
        LaunchState.Done -> "Completed"
        LaunchState.Refused -> "Not promoted"
        LaunchState.Stopped -> "Stopped"
    }

    data class Dash(
        val views: Int,
        val reach: Int,
        val clicks: Int,
        val follows: Int,
        val likes: Int,
        val daily: List<Pair<String, Int>>,
    )

    fun dashboard(launches: List<Launch>): Dash {
        val views = launches.sumOf { it.people }
        val clicks = launches.sumOf { it.visits }
        val follows = launches.sumOf { it.follows }
        val likes = launches.sumOf { it.likes }
        val days = listOf("Day 1", "Day 2", "Day 3", "Day 4", "Day 5", "Day 6", "Day 7")
        val daily = days.mapIndexed { i, name ->
            name to launches.sumOf { it.byDay.getOrElse(i) { 0 } }
        }
        return Dash(views, views, clicks, follows, likes, daily)
    }
}
