package com.devbangs.orbit

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real notifications on a real Android, from the moment an alert arrives to the tap that opens it. No network here, so none has its words. */
@RunWith(AndroidJUnit4::class)
class AlertsOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("orbit", 0)
    private val me = "11111111-2222-3333-4444-555555555555"; private val chat = "aaaaaaaa-2222-3333-4444-555555555555"; private val post = "bbbbbbbb-2222-3333-4444-555555555555"
    private fun alert(kind: AlertKind, actor: String = "ama", to: String = me) = Alert(kind, to, actor, null, chat.takeIf { kind == AlertKind.Message }, post.takeIf { kind == AlertKind.Comment }, post.takeIf { kind == AlertKind.Live })
    private fun shown(): Map<String, Notification> = manager.activeNotifications.filter { it.tag != null }.associate { it.tag to it.notification }
    private fun until(what: String, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + 40_000; while (!ok()) { assertTrue("waited for $what, have ${shown().keys}", SystemClock.uptimeMillis() < end); SystemClock.sleep(150) } }

    @Before
    fun signedIn() {
        manager.cancelAll(); Alerts.inFront = false
        prefs.edit().putString("auth_uid", me).putBoolean("alerts_on", true).remove("muted").commit()
        Alerts.load(app)
    }

    @After
    fun signedOut() { manager.cancelAll(); prefs.edit().remove("auth_uid").remove("alerts_on").remove("alerts_answered").remove("muted").commit(); Alerts.load(app) }

    @Test
    fun aRunOfMessagesIsOneConversation() {
        repeat(3) { Alerts.arrived(app, alert(AlertKind.Message)) }
        until("the message") { shown().size == 1 }
        val n = shown().getValue("chat-$chat")
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)!!
        assertEquals(listOf("Sent you a message", "Sent you a message", "Sent you a message"), style.messages.map { it.text.toString() })
        assertEquals("ama", style.messages.last().person?.name); assertEquals("messages", n.channelId)
        assertEquals("a reply can be typed right there", "reply", n.actions.single().remoteInputs.single().resultKey)
        assertEquals("a locked phone only says who", "ama" to "Sent you a message", n.publicVersion.extras.getString(Notification.EXTRA_TITLE) to n.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        Alerts.arrived(app, alert(AlertKind.Comment)); Alerts.arrived(app, alert(AlertKind.Live, "ben"))
        until("three things") { shown().size == 3 }
        assertEquals("ama commented" to "ben is live", shown().getValue("post-$post").extras.getString(Notification.EXTRA_TITLE) to shown().getValue("live-$post").extras.getString(Notification.EXTRA_TITLE))
        Log.i("AlertsTest", manager.notificationChannels.joinToString { "${it.name} ${it.importance}" })
        Alerts.clear(app) { it == "chat-$chat" }
        until("the read one gone") { shown().keys == setOf("post-$post", "live-$post") }
    }

    @Test
    fun nothingShowsWhenItShouldNot() {
        Alerts.arrived(app, alert(AlertKind.Message, to = chat))
        prefs.edit().putStringSet("muted", setOf("ama")).commit(); Alerts.arrived(app, alert(AlertKind.Message)); prefs.edit().remove("muted").commit()
        Alerts.inFront = true; Alerts.arrived(app, alert(AlertKind.Message)); Alerts.inFront = false
        SystemClock.sleep(1500); assertEquals(emptySet<String>(), shown().keys)
        // Logging out takes what is there with it, and what comes after never shows.
        prefs.edit().putString("alerts_address", "an-address-for-this-phone").commit()
        Alerts.arrived(app, alert(AlertKind.Message)); until("one") { shown().size == 1 }
        tools.runOnMainSync { Auth.signOut(app) }
        until("none") { shown().isEmpty() }
        Alerts.arrived(app, alert(AlertKind.Message)); SystemClock.sleep(1000)
        assertEquals(emptySet<String>(), shown().keys); assertTrue("and they will be asked again", !Alerts.on && !Alerts.answered)
    }

    @Test
    fun aTapGoesToTheRightPlaceInTheOrbitThatIsOpen() {
        Alerts.arrived(app, alert(AlertKind.Message)); until("one") { shown().size == 1 }
        val first = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        SystemClock.sleep(3000)
        val seen = ArrayList<Alert>()
        tools.runOnMainSync { Alerts.tapped = null }
        val watch = Thread { while (!Thread.interrupted()) { Alerts.tapped?.let { if (it !in seen) seen += it }; try { Thread.sleep(5) } catch (_: InterruptedException) { return@Thread } } }.also { it.start() }
        shown().getValue("chat-$chat").contentIntent.send()
        until("the tap") { seen.isNotEmpty() }
        watch.interrupt()
        assertEquals(alert(AlertKind.Message), seen.single())
        until("it to be dealt with") { Alerts.tapped == null }
        assertTrue("the same Orbit, not a second one", !first.isFinishing && !first.isDestroyed)
        assertNull("opening this screen again doesn't repeat it", Alerts.from(first.intent))
        assertTrue(Alerts.inFront)
        tools.runOnMainSync { first.finish() }
    }

    /** Typed under the alert, the way Android hands it over. Without a network it can't be sent, and that must be said there too. */
    @Test
    fun aReplyThatCannotBeSentIsNotLostQuietly() {
        Alerts.arrived(app, alert(AlertKind.Message)); until("one") { shown().size == 1 }
        val action = shown().getValue("chat-$chat").actions.single()
        val typed = Intent().also { android.app.RemoteInput.addResultsToIntent(action.remoteInputs, it, android.os.Bundle().apply { putCharSequence("reply", "On my way") }) }
        action.actionIntent.send(app, 0, typed)
        fun lines() = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(shown().getValue("chat-$chat"))!!.messages.map { "${it.person?.name}: ${it.text}" }
        until("an answer") { lines().size == 2 }
        Log.i("AlertsTest", "${lines()}")
        assertTrue("${lines()}", lines().last().startsWith("Orbit: "))
        assertEquals("and it can be tried again", 1, shown().getValue("chat-$chat").actions.size)
    }

    /** This Android has no Google services, like some phones. That has to be said, not crash. */
    @Test
    fun aPhoneWithoutGoogleIsToldSo() {
        prefs.edit().remove("alerts_on").commit(); Alerts.load(app)
        val why = runBlocking { Alerts.turnOn(app) }
        Log.i("AlertsTest", "$why")
        assertNotNull(why); assertTrue(!Alerts.on)
    }
}
