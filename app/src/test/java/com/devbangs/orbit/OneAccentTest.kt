package com.devbangs.orbit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Orbit has one accent, and it is Signal. This holds the app to the Design rules in README.md, whoever writes the next
 * screen. If it fails, use the part it names. Don't add a file to a list below to get past it: that is a change of the
 * rules, and it starts in README.md with the owner.
 */
class OneAccentTest {
    private val root = listOf(File("."), File("..")).first { File(it, "docs/BRAND.md").isFile }
    private val sources = File(root, "app/src/main/java/com/devbangs/orbit").listFiles()!!.filter { it.extension == "kt" }.associate { it.name to it.readText() }
    private val themes = listOf(OrbitDarkColors, OrbitLightColors)
    private fun contrast(a: Color, b: Color): Float { val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (hi + 0.05f) / (lo + 0.05f) }

    private fun code(text: String) = text.lines().joinToString("\n") { if (it.trim().startsWith("//") || it.trim().startsWith("*") || it.trim().startsWith("/**")) "" else it }

    /** What stands between the brackets of every call of [call], however many lines and conditions it has. */
    private fun inside(call: String, text: String): List<String> = Regex("(?<!\\w)$call\\(").findAll(text).map { m ->
        var depth = 1; var i = m.range.last + 1
        while (depth > 0 && i < text.length) { if (text[i] == '(') depth++ else if (text[i] == ')') depth--; i++ }
        text.substring(m.range.last + 1, i - 1)
    }.toList()

    private fun check(what: String, except: Map<String, Int>, find: (String) -> List<String>) {
        val found = sources.mapValues { (_, text) -> find(code(text)).map { it.replace(Regex("\\s+"), " ").take(150) } }.filter { (name, hits) -> hits.size != (except[name] ?: 0) }
        assertTrue("$what\n" + found.entries.joinToString("\n") { (name, hits) -> "$name (${hits.size}, expected ${except[name] ?: 0})\n  " + hits.joinToString("\n  ") }, found.isEmpty())
    }

    /** White or ink that can't be seen through. */
    private val pale = Regex("(?<![\\w.])(OrbitBone|White|(c|look|colors|OrbitTheme\\.colors)\\.ink)(?!\\.copy|\\w)")

    @Test
    fun noButtonIsEverWhiteOrBlack() {
        for (c in themes) for (role in ButtonRole.entries) {
            val fill = buttonPaint(role, c).fill
            assertTrue("$role, dark=${c.isDark}", fill.alpha < 0.2f || fill == OrbitSignal || fill == OrbitClay)
        }
        assertEquals("the main button is the same by day and by night", buttonPaint(ButtonRole.Signal, OrbitDarkColors).fill, buttonPaint(ButtonRole.Signal, OrbitLightColors).fill)
    }

    @Test
    fun whatIsChosenOrNewCanBeSeenAndIsNeverFilled() {
        for (c in themes) {
            val on = choicePaint(true, c); val off = choicePaint(false, c)
            assertTrue("a filled shape is a button, not a choice", on.fill.alpha < 0.2f)
            assertTrue("the edge, dark=${c.isDark}", contrast(on.edge.compositeOver(c.bg), c.bg) >= 3f)
            for (paint in listOf(on, off)) { val under = paint.fill.compositeOver(c.bg); assertTrue("the words, dark=${c.isDark}", contrast(paint.ink, under) >= 4.5f) }
            assertTrue("the dot for something new, dark=${c.isDark}", contrast(c.signalText.compositeOver(c.bg), c.bg) >= 3f)
        }
        val white = Color(1f, 1f, 1f)
        for (on in listOf(true, false)) assertTrue("a tool on a white video", contrast(toolPaint(on).ink, toolPaint(on).fill.compositeOver(white)) >= 3f)
    }

    /** A white shape is only ever a picture, a card of words or a signature piece. Every number here was looked at by hand. */
    @Test
    fun nothingIsPaintedWhiteByHand() = check(
        "Use OrbitButton or LiveButton for a button, OrbitChip, LiveChoice or Modifier.choice for a choice, CountBadge or NewDot for news",
        mapOf(
            "EditorScreen.kt" to 3, // the playhead and the handles of the trim strip, and the light card for words on a video
            "Inbox.kt" to 1, // what you wrote yourself
            "LiveOverlays.kt" to 1, // Host, Mod and Guest beside a name
            "SettingsPages.kt" to 2, // a small drawing of a page
            "Shutter.kt" to 1, // the shutter
            "TextPosts.kt" to 1, // the light card of a text post
            "Ui.kt" to 1, // what an icon is called, under a mouse
        )
    ) { inside("background", it).filter { paint -> pale.containsMatchIn(paint) } }

    /** Round or pill-shaped and black: on a light page that is a black button. */
    @Test
    fun nothingIsPaintedBlackByHand() = check("Use OrbitButton, or a quiet fill", emptyMap()) {
        Regex("clip\\((CircleShape|RoundedCornerShape\\(OrbitRadius\\.pill\\))\\)\\s*\\.background\\((OrbitVoid|Ink)\\)").findAll(it).map { m -> m.value }.toList()
    }

    /** The other half: an edge in white or ink around what is chosen. */
    @Test
    fun whatIsChosenIsNeverMarkedInWhite() = check(
        "Use Modifier.choice, or OrbitSignal where the page is always dark and colors.signalText where it isn't",
        mapOf(
            "CreateFlow.kt" to 1, // the frame of your last video, beside the shutter
            "EditorScreen.kt" to 2, // the frames on the trim and cover strips
            "LiveSetupUi.kt" to 1, // the frame of a cover that is set
            "PhotosUi.kt" to 1, // the frame of the photo being cropped
            "PromoteHome.kt" to 1, // the empty check on a video
        )
    ) { inside("border", it).filter { paint -> pale.containsMatchIn(paint) } }

    @Test
    fun everyLimeButtonIsTheSharedOne() = check(
        "Use OrbitButton with ButtonRole.Signal",
        mapOf(
            "LiveOverlays.kt" to 2, // send, and new messages
            "LiveRoomScreen.kt" to 1, // sharing your screen
            "PromoteHome.kt" to 1, // a drawing of the feed
        )
    ) { Regex("background\\((OrbitSignal|c\\.signal)\\)[^\\n]*\\n?[^\\n]*noRippleClickable").findAll(it).map { m -> m.value }.toList() }

    /** The rules people and sessions read are the ones the app follows. */
    @Test
    fun theReadmeSaysWhatTheCodeDoes() {
        val readme = File(root, "README.md").readText()
        val rules = readme.substringAfter("\n## Design rules", "").substringBefore("\n## ")
        assertTrue("README.md needs its Design rules", rules.isNotBlank())
        fun hex(c: Color) = "#%02X%02X%02X".format((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())
        mapOf("Void" to OrbitVoid, "Bone" to OrbitBone, "Signal" to OrbitSignal, "Signal Dark" to OrbitSignalDark, "Clay" to OrbitClay, "Heart Red" to OrbitHeartRed).forEach { (name, c) ->
            assertTrue("$name ${hex(c)}", Regex("\\*\\*$name\\*\\* \\| `${hex(c)}`").containsMatchIn(rules))
        }
        ButtonRole.entries.forEach { assertTrue("README.md leaves out the button ${it.name}", "`${it.name}`" in rules) }
        for (part in listOf("OrbitButton", "LiveButton", "OrbitChip", "LiveChoice", "Modifier.choice", "CountBadge", "NewDot", "OrbitSwitch")) {
            assertTrue("README.md names $part", "`$part`" in rules)
            assertTrue("$part is gone from the code", sources.values.any { Regex("fun (Modifier\\.)?${part.removePrefix("Modifier.")}\\(").containsMatchIn(it) })
        }
        assertTrue("CLAUDE.md sends every session there", "Design rules" in File(root, "CLAUDE.md").readText())
        assertTrue("GitHub runs these tests", "gradle :app:testDebugUnitTest" in File(root, ".github/workflows/app-tests.yml").readText())
    }
}
