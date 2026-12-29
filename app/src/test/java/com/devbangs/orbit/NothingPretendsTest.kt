package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps out what was cleaned up: buttons and switches that do nothing, guesses saved as facts, and off-brand looks. */
class NothingPretendsTest {
    private val sources: Map<String, String> = listOf("src/main/java/com/devbangs/orbit", "app/src/main/java/com/devbangs/orbit")
        .map { File(it) }.first { it.isDirectory }.listFiles()!!.filter { it.extension == "kt" }.associate { it.name to it.readText() }

    private fun nowhere(what: String, pattern: Regex, except: Set<String> = emptySet()) {
        val found = sources.filterKeys { it !in except }.flatMap { (name, text) ->
            text.lines().filter { !it.trim().startsWith("//") && !it.trim().startsWith("*") && !it.trim().startsWith("/**") && pattern.containsMatchIn(it) }.map { "$name: ${it.trim()}" }
        }
        assertTrue("$what\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test
    fun noButtonOnlySaysComingSoon() = nowhere("Finish it or leave it out", Regex("coming soon|placeholder awaiting|not available yet", RegexOption.IGNORE_CASE))

    @Test
    fun everySwitchInSettingsIsReadSomewhereElse() {
        Comfort.entries.forEach { option ->
            val readers = sources.filterKeys { it != "Settings.kt" && it != "SettingsPages.kt" && it != "Comfort.kt" }.filterValues { "Comfort.${option.name}.on" in it }.keys +
                if (option == Comfort.DataSaver) sources.filterKeys { it != "Settings.kt" && it != "SettingsPages.kt" && it != "Comfort.kt" }.filterValues { "Comfort.savingData(" in it }.keys else emptySet()
            assertTrue("${option.name} is a switch that does nothing", readers.isNotEmpty())
        }
        nowhere("Settings that save outside Comfort are easy to forget to read", Regex("\"setting_"), setOf("Comfort.kt"))
    }

    @Test
    fun onlyTheSixColoursAndOnlyPhosphorIcons() {
        nowhere("Use a colour from Theme.kt", Regex("Color\\(0x|Color\\.(White|Black|Red|Gray|Yellow|Blue|Green)\\b"), setOf("Theme.kt"))
        nowhere("Use an icon from PhosphorIcons.kt", Regex("\\bIcons\\.|material\\.icons"))
        nowhere("Nothing smaller than 11", Regex("fontSize = ([0-9]|10)\\.sp"))
        nowhere("Use Notice, not Android's toast", Regex("Toast\\."))
    }

    @Test
    fun peopleNeverReadAVendorNameOrAnErrorCode() =
        nowhere("Say it in words", Regex("(UploadException|Notice\\.show|errorMessage)\\(.*\"[^\"]*(Supabase|LiveKit|Edge Function|HTTP)"))

    @Test
    fun privacyIsNeverSavedFromAGuess() {
        nowhere("Defaults over unread settings can open a private account", Regex("\\?: PrivacySettings\\(\\)|savePrivacy"))
        val before = PrivacySettings(privateAccount = true, whoCanMessage = "friends", hideLiked = true)
        val body = SupabaseApi.privacyChanges(before, before.copy(hideLiked = false))
        assertEquals(listOf("hide_liked"), body.keys().asSequence().toList())
        assertEquals(0, SupabaseApi.privacyChanges(before, before).length())
    }

    @Test
    fun autoplayDecidesWhoStartsAVideo() {
        assertFalse(FeedTouch().isPaused(3, autoplay = true))
        assertTrue(FeedTouch().tap(3, autoplay = true).isPaused(3, autoplay = true))
        assertFalse(FeedTouch().tap(3, autoplay = true).isPaused(4, autoplay = true))
        assertTrue(FeedTouch().isPaused(3, autoplay = false))
        val started = FeedTouch().tap(3, autoplay = false)
        assertFalse(started.isPaused(3, autoplay = false))
        assertTrue(started.isPaused(4, autoplay = false))
        assertTrue(started.tap(3, autoplay = false).isPaused(3, autoplay = false))
    }

    @Test
    fun draftsSurviveDamageAndStayWithTheirOwner() {
        val a = Draft("a", "a.mp4", "Line one\nline two \uD83D\uDD25", "friends", 10, "ama")
        val b = Draft("b", "b.mov", "", "public", 20, "")
        val c = Draft("c", "c.mp4", "", "orbit", 30, "ben")
        assertEquals(listOf(a, b, c), Drafts.decode(Drafts.encode(listOf(a, b, c))))
        assertEquals(listOf("b", "a"), Drafts.visibleTo(listOf(a, b, c), "ama").map { it.id })
        assertEquals(emptyList<Draft>(), Drafts.decode("not json"))
        assertEquals(listOf(a), Drafts.decode("[{\"id\":\"x\"}," + Drafts.encode(listOf(a)).drop(1)))
        assertEquals("a draft may only name a file in its own folder", emptyList<Draft>(), Drafts.decode("[{\"id\":\"x\",\"file\":\"../prefs.xml\"}]"))
        assertEquals("public", Drafts.decode("[{\"id\":\"x\",\"file\":\"a.mp4\",\"visibility\":\"??\"}]").single().visibility)
    }

    @Test
    fun thumbnailsNeverDeleteAFileTheyDidNotMake() {
        val thumbs = sources.getValue("VideoThumbs.kt")
        val local = thumbs.substringAfter("private fun extract(").substringBefore("downloadTemp(")
        assertTrue(local.contains("if (!url.startsWith(\"http\")) return"))
        assertFalse(thumbs.substringAfter("private fun downloadTemp(").contains("removePrefix(\"file://\")"))
    }

    @Test
    fun zoomGoesThroughWhatTheLensCanDo() {
        assertEquals(1f, nextZoom(0.5f, 0.5f..8f)); assertEquals(2f, nextZoom(1f, 0.5f..8f)); assertEquals(5f, nextZoom(2.4f, 0.5f..8f)); assertEquals(0.5f, nextZoom(5f, 0.5f..8f))
        assertEquals(2f, nextZoom(1f, 1f..3f)); assertEquals(1f, nextZoom(2f, 1f..3f)); assertEquals(1f, nextZoom(1f, 1f..1f))
        assertEquals("1x", zoomLabel(1f)); assertEquals("0.5x", zoomLabel(0.5f)); assertEquals("2.3x", zoomLabel(2.31f))
    }

    @Test
    fun postingNeedsNoAccessToTheGallery() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map { File(it) }.first { it.isFile }.readText()
        assertFalse(Regex("READ_MEDIA_(IMAGES|VIDEO|VISUAL)").containsMatchIn(manifest))
        nowhere("Android's picker needs no permission", Regex("READ_MEDIA_(IMAGES|VIDEO|VISUAL)"))
        // Songs are the one thing Orbit lists itself. Before Android 13 the only question for that is about all files, so it stops there.
        assertTrue(Regex("READ_EXTERNAL_STORAGE\" android:maxSdkVersion=\"32\"").containsMatchIn(manifest))
        nowhere("Only the song list asks", Regex("READ_MEDIA_AUDIO|READ_EXTERNAL_STORAGE"), except = setOf("Songs.kt"))
    }
}
