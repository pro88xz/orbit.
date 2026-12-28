package com.devbangs.orbit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlertsTest {
    private val me = "11111111-2222-3333-4444-555555555555"; private val chat = "aaaaaaaa-2222-3333-4444-555555555555"
    private val message = mapOf("kind" to "message", "to" to me, "actor" to "ama.cooks", "conversation" to chat, "notification" to chat)

    @Test
    fun anAlertSurvivesBeingPassedOn() {
        val a = Alert.of(message::get)!!
        assertEquals(message, a.toMap()); assertEquals(a, Alert.of(a.toMap()::get)); assertEquals("chat-$chat", a.tag)
    }

    /** Another app can start Orbit with anything it likes in its hands. */
    @Test
    fun nonsenseIsNotAnAlert() {
        assertNull(Alert.of { null })
        listOf("kind" to "penalty", "to" to "me", "to" to "$me' or 1=1", "actor" to "ama cooks", "actor" to "../x", "actor" to "", "conversation" to "x").forEach { (k, v) -> assertNull("$k=$v", Alert.of((message + (k to v))::get)) }
        assertNull("a comment needs its video", Alert.of((message + ("kind" to "comment"))::get)); assertNull("a live needs its room", Alert.of((message + ("kind" to "live"))::get))
        assertNull("an odd address inside is dropped", Alert.of((message + ("notification" to "1; drop"))::get)!!.notification)
    }

    @Test
    fun onlyTheRightPersonAtTheRightTime() {
        val a = Alert.of(message::get)!!
        assertTrue(Alerts.wanted(a, me, on = true, inFront = false, quiet = false))
        assertFalse("somebody else logged in on this phone", Alerts.wanted(a, chat, on = true, inFront = false, quiet = false)); assertFalse("nobody did", Alerts.wanted(a, null, on = true, inFront = false, quiet = false))
        assertFalse("switched off here", Alerts.wanted(a, me, on = false, inFront = false, quiet = false)); assertFalse("Orbit is on screen", Alerts.wanted(a, me, on = true, inFront = true, quiet = false))
        assertFalse("muted or blocked", Alerts.wanted(a, me, on = true, inFront = false, quiet = true))
    }

    @Test
    fun aSwitchSendsOnlyItself() {
        val before = PrivacySettings(privateAccount = true)
        assertEquals("""{"alert_lives":false}""", SupabaseApi.privacyChanges(before, before.copy(alertLives = false)).toString())
        assertEquals(0, SupabaseApi.privacyChanges(before, before).length())
    }

    @Test
    fun orbitGivesGoogleNothingItWasNotAskedTo() {
        fun file(path: String) = listOf(path, "app/$path").map(::File).first { it.isFile }.readText()
        val manifest = file("src/main/AndroidManifest.xml"); val build = file("build.gradle.kts")
        assertTrue("no address for a phone before its owner says so", Regex("firebase_messaging_auto_init_enabled\"\\s+android:value=\"false\"").containsMatchIn(manifest))
        assertFalse("no analytics", build.contains("firebase-analytics") || build.contains("play-services-ads"))
        // The four names the release build has to keep, because Google's code finds them by name.
        val keep = file("src/main/res/raw/keep.xml"); Regex("name=\"(\\w+)\"").findAll(file("src/main/res/values/firebase.xml")).map { it.groupValues[1] }.toList().also { assertEquals(4, it.size) }.forEach { assertTrue(it, "@string/$it" in keep) }
        // The key that sends alerts must never be in the app or the repository.
        listOf(file("src/main/res/values/firebase.xml"), file("src/main/java/com/devbangs/orbit/Alerts.kt")).forEach { assertFalse("PRIVATE KEY" in it) }
    }

    /** A blocking download ignores being cancelled. It used to hold an alert back for as long as it was stuck. */
    @Test
    fun aStuckDownloadDoesNotHoldAnAlertBack() {
        val began = System.currentTimeMillis()
        assertNull(Alerts.within(200) { withContext(Dispatchers.IO) { Thread.sleep(3_000); "words" } })
        assertTrue("it went on without it", System.currentTimeMillis() - began < 1_500)
        assertEquals("words", Alerts.within(2_000) { "words" })
        assertNull("one that breaks", Alerts.within<String>(2_000) { error("no") })
    }
}
