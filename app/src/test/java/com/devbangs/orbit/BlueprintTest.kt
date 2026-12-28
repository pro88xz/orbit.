package com.devbangs.orbit

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Holds docs/BLUEPRINT.md to its word: colours are measured, sizes sit on the grid, and screens don't invent their own. */
class BlueprintTest {
    private fun contrast(a: Color, b: Color): Float { val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (hi + 0.05f) / (lo + 0.05f) }
    private val themes = listOf(OrbitDarkColors, OrbitLightColors)

    @Test
    fun everyButtonCanBeReadAndTheMainOnesCanBeSeen() {
        for (c in themes) for (role in ButtonRole.entries) {
            val paint = buttonPaint(role, c)
            val on = paint.fill.compositeOver(c.bg)
            assertTrue("$role words, dark=${c.isDark}: ${contrast(paint.ink, on)}", contrast(paint.ink, on) >= 4.5f)
            // Either the shape stands out by itself or it is lifted off the page. Signal on Bone can only do the second.
            if (role == ButtonRole.Signal || role == ButtonRole.Solid || role == ButtonRole.Danger) assertTrue("$role shape, dark=${c.isDark}", contrast(on, c.bg) >= 3f || paint.lift)
        }
    }

    @Test
    fun wordsReadInBothThemesAndOverAnyVideo() {
        for (c in themes) {
            for ((name, ink) in listOf("ink" to c.ink, "muted" to c.muted, "clay" to c.clay, "signalText" to c.signalText)) {
                val seen = ink.compositeOver(c.bg)
                assertTrue("$name, dark=${c.isDark}: ${contrast(seen, c.bg)}", contrast(seen, c.bg) >= 4.5f)
            }
            // The quiet surface under a field still has to carry a hint.
            val field = c.ink.copy(alpha = OrbitAlpha.fill).compositeOver(c.bg)
            assertTrue(contrast(c.muted.compositeOver(field), field) >= 4.5f)
        }
        val white = Color(1f, 1f, 1f)
        assertTrue("an icon on its disc", contrast(OrbitBone, OrbitVoid.copy(alpha = OrbitAlpha.control).compositeOver(white)) >= 3f)
        assertTrue("words on a panel", contrast(OrbitBone, OrbitVoid.copy(alpha = OrbitAlpha.panel).compositeOver(white)) >= 4.5f)
    }

    @Test
    fun sizesSitOnTheGrid() {
        val grid = ButtonSize.entries.flatMap { listOf(it.height, it.side, it.icon, it.gap) } +
            listOf(OrbitPhoto.inline, OrbitPhoto.small, OrbitPhoto.row, OrbitPhoto.large, OrbitPhoto.profile, OrbitIcon.small, OrbitIcon.button, OrbitIcon.bar, OrbitIcon.feed) +
            listOf(OrbitFrame.topBar, OrbitFrame.wordmark, OrbitFrame.wordmarkInLine, OrbitFrame.tab, OrbitFrame.tabMark, OrbitFrame.field, OrbitFrame.railNarrow, OrbitFrame.railWide, OrbitFrame.feedActions, OrbitFrame.feedAction)
        grid.forEach { assertEquals("$it", 0f, it.value % 4f, 0f) }
        OrbitText.run { listOf(display, title, section, name, body, label, meta, micro, countdown) }.forEach { assertEquals(0f, it.lineHeight.value % 4f, 0f); assertTrue(it.fontSize.value >= 11f) }
        assertTrue(ButtonSize.Large.height >= OrbitSpace.touch)
    }

    @Test
    fun theShutterIsTheCreateButtonTwice() {
        assertEquals(OrbitNav.CREATE_RING_DP * 2f, OrbitShutter.ring.value, 0f)
        assertEquals(OrbitNav.CREATE_DISC_DP / OrbitNav.CREATE_RING_DP.toFloat(), OrbitShutter.disc / OrbitShutter.ring, 0.0001f)
        assertEquals(OrbitNav.CREATE_RING_STROKE_DP / OrbitNav.CREATE_RING_DP.toFloat(), OrbitShutter.stroke / OrbitShutter.ring, 0.0001f)
        assertEquals(OrbitNav.CREATE_SATELLITE_DOT_DP * 2f, OrbitShutter.satellite, 0f)
    }

    @Test
    fun aProfileIsDrawnFromWhatSomebodyMade() {
        fun video(views: Int, at: String = "2026-01-01T00:00:00Z") = FeedPost("a", "", "", "", "0", "0", videoUrl = "https://v/$views", viewCount = views, createdAt = at)
        val now = LiveLogic.parseTimeMs("2026-12-28T12:00:00Z")
        val marks = OrbitPrint.marks(listOf(video(10, "2026-12-27T12:00:00Z"), video(10_000), video(0)), now)
        assertEquals("the newest is where every satellite is", OrbitNav.CREATE_SATELLITE_DEG, marks[0].degrees, 0f)
        assertEquals("the most watched is the longest", 1f, marks[1].reach, 0.001f); assertEquals(0f, marks[2].reach, 0f); assertTrue(marks[0].reach in 0.02f..0.2f)
        assertEquals(listOf(true, false, false), marks.map { it.fresh })
        assertEquals(15f, marks[0].degrees - marks[1].degrees, 0.001f)
        assertEquals(listOf(24, 24, 48, 72, 72), listOf(0, 24, 25, 49, 900).map(OrbitPrint::slots)); assertEquals(72, OrbitPrint.marks(List(200) { video(it) }, now).size)
        assertTrue("nobody has watched yet", OrbitPrint.marks(listOf(video(0)), now).all { it.reach == 0f })
        val all = listOf(video(5), video(900), video(70), video(3))
        assertEquals("pinned first, then the most watched", listOf(3, 900, 70), OrbitPath.moons(all, listOf("https://v/3", "https://v/gone"), 3).map { it.viewCount })
        val front = OrbitPath.spot(90f, 100f, 50f); val back = OrbitPath.spot(270f, 100f, 50f)
        assertEquals(1f, front.near, 0.001f); assertEquals(0f, back.near, 0.001f); assertTrue(front.y > 0 && back.y < 0)
        // The near side has to pass clear of the photo, or the video in front would cover the face.
        assertTrue(OrbitWorld.deep - OrbitWorld.moon / 2 > OrbitPhoto.profile / 2)
    }

    @Test
    fun theMosaicLosesNothingAndLeadsFromBothSides() {
        for (columns in 3..8) for (n in 0..60) {
            val videos = List(n) { FeedPost("a", "", "", "", "0", "0", videoUrl = "https://v/$it") }
            val parts = VideoMosaic.parts(videos, columns)
            assertEquals("$n in $columns", videos, parts.flatMap { if (it is VideoMosaic.Block) it.videos else (it as VideoMosaic.Plain).videos })
            assertEquals(parts.filterIsInstance<VideoMosaic.Block>().map { it.leadFirst }, parts.filterIsInstance<VideoMosaic.Block>().indices.map { it % 2 == 0 })
        }
        assertEquals(3, VideoMosaic.blockSize(3)); assertEquals(1, VideoMosaic.rows(2, 3)); assertEquals(2 + 2 + 2, VideoMosaic.rows(12, 3))
    }

    @Test
    fun keysDoWhatPeopleExpect() {
        val k = android.view.KeyEvent.KEYCODE_SPACE
        assertEquals("toggle", OrbitKeys.action(k, ctrl = false, onVideo = true)); assertEquals("nothing is taken from a page without a video", null, OrbitKeys.action(k, ctrl = false, onVideo = false))
        assertEquals("search", OrbitKeys.action(android.view.KeyEvent.KEYCODE_F, ctrl = true, onVideo = false)); assertEquals("place2", OrbitKeys.action(android.view.KeyEvent.KEYCODE_3, ctrl = true, onVideo = true)); assertEquals("copy stays copy", null, OrbitKeys.action(android.view.KeyEvent.KEYCODE_C, ctrl = true, onVideo = true))
        assertEquals("back", OrbitKeys.action(android.view.KeyEvent.KEYCODE_ESCAPE, ctrl = false, onVideo = false))
        assertEquals(null, scrollPlace(0, 9, 9)); assertEquals(1f, scrollPlace(30, 10, 40)!!.first, 0f)
    }

    @Test
    fun theWindowDecidesTheFrame() {
        fun at(w: Int, h: Int, p: Posture = Posture.Flat, hinge: Int = 0) = OrbitWindow(DpSize(w.dp, h.dp), p, hinge.dp)
        assertFalse(at(393, 852).rail); assertFalse(at(320, 568).twoPanes)
        assertTrue("a phone on its side", at(852, 393).rail && at(852, 393).sidePanel)
        assertTrue("a foldable opened", at(673, 841).rail); assertFalse(at(673, 841).twoPanes)
        assertTrue("held like a book, the hinge parts it", at(673, 841, Posture.Book, 336).twoPanes)
        assertEquals(256.dp.coerceAtLeast(280.dp), at(673, 841, Posture.Book, 336).listPane(593.dp))
        assertTrue(at(1280, 800).twoPanes && at(1280, 800).wideRail)
        assertEquals(3, at(393, 852).columns(393.dp)); assertEquals(3, at(320, 568).columns(320.dp)); assertEquals(6, at(1280, 800).columns(1060.dp)); assertEquals(8, at(2000, 1200).columns(1900.dp))
        assertEquals(Posture.Tabletop, postureOf(halfOpen = true, separating = true, horizontal = true)); assertEquals(Posture.Flat, postureOf(halfOpen = false, separating = false, horizontal = false))
    }

    // ── Screens follow it ──

    private val sources = listOf("src/main/java/com/devbangs/orbit", "app/src/main/java/com/devbangs/orbit").map { File(it) }.first { it.isDirectory }
        .listFiles()!!.filter { it.extension == "kt" }.associate { it.name to it.readText() }

    /**
     * Where the numbers are set, files that draw pictures instead of screens, and screens other branches were writing when
     * the blueprint arrived: LIVE, the age and rules pages, Nearby, Discover's choices and deleting a video. A guard about text sizes is no reason to hold up
     * their work. Move those screens over once they are quiet, and take them off this list.
     */
    private fun apart(file: String) = file in setOf(
        "Design.kt", "Theme.kt", "Blueprint.kt", "CameraQuality.kt", "NightMerge.kt", "EditModel.kt", "VideoMaker.kt", "VideoClean.kt", "VideoCleanShaders.kt",
        "Ages.kt", "Legal.kt", "Nearby.kt", "DiscoverUi.kt", "DeleteVideo.kt"
    ) || file.startsWith("Live")

    private fun nowhere(what: String, pattern: Regex) {
        val found = sources.filterKeys { !apart(it) }.flatMap { (name, text) -> text.lines().filter { !it.trim().startsWith("//") && !it.trim().startsWith("*") && pattern.containsMatchIn(it) }.map { "$name: ${it.trim().take(120)}" } }
        assertTrue("$what (${found.size})\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test fun cornersComeFromTheBlueprint() = nowhere("Use OrbitRadius", Regex("RoundedCornerShape\\((topStart = )?\\d"))
    @Test fun wordsComeFromTheBlueprint() = nowhere("Use OrbitText or OrbitType", Regex("fontSize = \\d"))
    @Test fun thereAreFourWeights() = nowhere("Normal, Medium, SemiBold and Bold", Regex("FontWeight\\.(Black|ExtraBold|Light|Thin|W\\d)"))
    /** The camera's two shades are measured against what the lens sees. NightMergeTest holds those. */
    @Test fun seeThroughComesFromTheBlueprint() = nowhere("Use OrbitAlpha", Regex("^(?!.*verticalGradient\\(.*alpha = \\.(25|35)f).*(Orbit(Bone|Void|Signal|Clay)|ink)\\.copy\\(alpha = 0?\\.\\d"))
    @Test fun buttonsAreNotMadeByHand() {
        nowhere("Use OrbitButton with ButtonRole.Signal", Regex("height\\((44|48|52|54|56)\\.dp\\).*background\\(OrbitSignal"))
        nowhere("Use OrbitButton", Regex("\\bButton\\(\\s*onClick|ButtonDefaults"))
        nowhere("Use an icon, not a character", Regex("Text\\(\"(←|→|✕|×|▶|\\\\u2190)"))
    }
}
