package com.devbangs.orbit

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.concurrent.thread
import kotlin.coroutines.resume

internal enum class AlertKind(val id: String, val channel: String, val label: String) {
    Message("message", "messages", "Messages"), Comment("comment", "comments", "Comments and replies"), Live("live", "lives", "Lives"),
    /** Somebody's own planned live starts in a quarter of an hour. */
    Plan("plan", "lives", "Lives")
}

/**
 * What reaches the phone: that something happened, who did it and where to look. Never the words. Everything in it came
 * over the network or from another app's tap, so nothing is used before it is checked.
 */
internal data class Alert(val kind: AlertKind, val to: String, val actor: String, val notification: String?, val conversation: String?, val post: String?, val stream: String?) {
    /** Alerts about the same thing take each other's place. */
    val tag: String get() = when (kind) { AlertKind.Message -> "chat-$conversation"; AlertKind.Comment -> "post-$post"; AlertKind.Live -> "live-$stream"; AlertKind.Plan -> "plan" }

    fun toMap(): Map<String, String> = buildMap {
        put("kind", kind.id); put("to", to); put("actor", actor)
        notification?.let { put("notification", it) }; conversation?.let { put("conversation", it) }; post?.let { put("post", it) }; stream?.let { put("stream", it) }
    }

    companion object {
        private val ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private val NAME = Regex("[A-Za-z0-9._]{1,40}")

        fun of(get: (String) -> String?): Alert? {
            fun id(name: String) = get(name)?.takeIf { ID.matches(it) }
            val kind = AlertKind.entries.firstOrNull { it.id == get("kind") } ?: return null
            val alert = Alert(kind, id("to") ?: return null, get("actor")?.takeIf { NAME.matches(it) } ?: return null, id("notification"), id("conversation"), id("post"), id("stream"))
            val where = when (kind) { AlertKind.Message -> alert.conversation; AlertKind.Comment -> alert.post; AlertKind.Live -> alert.stream; AlertKind.Plan -> alert.to }
            return alert.takeIf { where != null }
        }
    }
}

/** Alerts on this phone. Off until someone turns them on here, and gone again when they log out. */
internal object Alerts {
    private const val ON = "alerts_on"
    private const val ANSWERED = "alerts_answered"
    private const val ADDRESS = "alerts_address"
    private const val NOTE_ID = 1
    private const val EXTRA = "orbit.alert."
    private const val REPLY = "reply"

    /** Whether this person asked for alerts on this phone. */
    var on by mutableStateOf(false)
        private set
    /** Whether they were asked at all, and answered. */
    var answered by mutableStateOf(false)
        private set
    /** While Orbit is on screen it shows what is new by itself. */
    @Volatile var inFront = false
    /** An alert somebody tapped, waiting for the app to go there. */
    var tapped by mutableStateOf<Alert?>(null)

    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun load(c: Context) {
        on = prefs(c).getBoolean(ON, false)
        answered = prefs(c).getBoolean(ANSWERED, false)
    }

    /** Android has the last word, and people can change their mind there at any time. */
    fun allowed(c: Context): Boolean = NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun notNow(c: Context) {
        answered = true
        prefs(c).edit().putBoolean(ANSWERED, true).apply()
    }

    /** The address Google uses for this phone, or null where Google's services are missing or out of reach. */
    private suspend fun address(): String? = withTimeoutOrNull(20_000) {
        suspendCancellableCoroutine { wait ->
            runCatching { FirebaseMessaging.getInstance().token.addOnCompleteListener { if (wait.isActive) wait.resume(if (it.isSuccessful) it.result else null) } }
                .onFailure { if (wait.isActive) wait.resume(null) }
        }
    }

    /** Null when it worked, or why it didn't. */
    suspend fun turnOn(c: Context): String? {
        val address = address() ?: return "This phone couldn't be reached for alerts. It needs Google Play services and a connection."
        if (!SupabaseApi.registerPhone(c, address)) return "Couldn't turn alerts on. Check your connection and try again."
        channels(c)
        on = true
        answered = true
        prefs(c).edit().putBoolean(ON, true).putBoolean(ANSWERED, true).putString(ADDRESS, address).apply()
        return null
    }

    fun turnOff(c: Context) = stop(c, Session.access(c), answered = true)

    /** Called while the sign-in still works. Whoever uses this phone next must not see alerts meant for someone else. */
    fun loggedOut(c: Context) = stop(c, Session.access(c), answered = false)

    private fun stop(c: Context, token: String?, answered: Boolean) {
        val address = prefs(c).getString(ADDRESS, null)
        on = false
        this.answered = answered
        prefs(c).edit().putBoolean(ON, false).putBoolean(ANSWERED, answered).remove(ADDRESS).apply()
        if (address == null) return
        clear(c) { true }
        thread(name = "alerts-off") {
            Session.call("POST", "rest/v1/rpc/forget_phone", token, "application/json", JSONObject().put("p_token", address).toString().toByteArray())
            // Without a connection the server still has it. Giving the address up makes it useless either way.
            runCatching { FirebaseMessaging.getInstance().deleteToken() }
        }
    }

    /** Google changes a phone's address now and then. */
    suspend fun keepFresh(c: Context) {
        if (!on || Session.userId(c) == null) return
        val address = address() ?: return
        if (SupabaseApi.registerPhone(c, address)) prefs(c).edit().putString(ADDRESS, address).apply()
    }

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = c.getSystemService(NotificationManager::class.java)
        AlertKind.entries.forEach {
            manager.createNotificationChannel(NotificationChannel(it.channel, it.label, if (it == AlertKind.Comment) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH))
        }
    }

    /** Where Android keeps its own switches for Orbit. */
    fun systemSettings(c: Context) {
        val page = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
        else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))
        runCatching { c.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Whether an alert that arrived should be shown at all. */
    fun wanted(alert: Alert, me: String?, on: Boolean, inFront: Boolean, quiet: Boolean): Boolean = on && !inFront && !quiet && me != null && alert.to == me

    /**
     * Waits for [work] at most this long, then goes on without it. A download that is stuck can't be interrupted, so it is
     * left to finish by itself. Otherwise a weak signal would hold the alert back until Android gives up on it.
     */
    fun <T> within(ms: Long, work: suspend () -> T?): T? {
        val job = CoroutineScope(Dispatchers.IO).async { runCatching { work() }.getOrNull() }
        return runBlocking { withTimeoutOrNull(ms) { job.await() } }
    }

    /** Runs when an alert arrives, away from the main thread. It has a few seconds, so it never waits long for the words. */
    fun arrived(c: Context, alert: Alert) {
        val wantedThis = alert.kind == AlertKind.Plan || alert.kind == AlertKind.Live && LiveReminded.due(c, alert.actor)
        if (wantedThis) LiveReminded.told(c, alert.actor)
        val on = prefs(c).getBoolean(ON, false); val hidden = SafetyStore.hiddenFromFeed(c, alert.actor)
        // Orbit is open and shows most things by itself. Something they asked to be told, it says.
        if (inFront && wantedThis && wanted(alert, Session.userId(c), on, false, hidden)) {
            Handler(Looper.getMainLooper()).post { Notice.show(headline(alert), if (alert.kind == AlertKind.Plan) "Set up" else "Watch") { tapped = alert } }
            return
        }
        if (!wanted(alert, Session.userId(c), on, inFront, hidden)) return
        channels(c)
        if (alert.kind == AlertKind.Live) {
            val live = within(6_000) { LiveRepository.fetchStream(c, alert.stream!!) }
            if (live != null && !live.live) return
            show(c, alert, live?.title.orEmpty())
        } else if (alert.kind == AlertKind.Plan) {
            val plans = within(6_000) { LiveRepository.anyone(c, "live_dates_near", JSONObject()).let { if (it.first in 200..299) LiveDateLogic.parse(it.second) else null } }
            // Called off in the meantime. Without an answer it is better to say so than not.
            val mine = plans?.let { all -> all.firstOrNull { it.mine } ?: return }
            show(c, alert, mine?.let { "${it.title}. ${liveDateLabel(c, it.at)}" }.orEmpty())
        } else show(c, alert, alert.notification?.let { id -> within(6_000) { SupabaseApi.noticeWords(c, id) } }.orEmpty())
    }

    private fun open(c: Context, alert: Alert): PendingIntent {
        // Brings the Orbit that is already open forward, and tells it where to go.
        val intent = Intent(c, MainActivity::class.java).setAction("open-${alert.tag}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        alert.toMap().forEach { (k, v) -> intent.putExtra(EXTRA + k, v) }
        return PendingIntent.getActivity(c, alert.tag.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun from(intent: Intent?): Alert? = intent?.let { i -> Alert.of { i.getStringExtra(EXTRA + it) } }

    private fun builder(c: Context, alert: Alert) = NotificationCompat.Builder(c, alert.kind.channel)
        .setSmallIcon(R.drawable.ic_stat_orbit).setColor(OrbitVoid.toArgb()).setAutoCancel(true).setContentIntent(open(c, alert))
        .setPriority(if (alert.kind == AlertKind.Comment) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)

    private fun current(c: Context, tag: String): Notification? =
        c.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == tag }?.notification

    fun headline(alert: Alert): String = when (alert.kind) {
        AlertKind.Message -> alert.actor; AlertKind.Comment -> "${alert.actor} commented"; AlertKind.Live -> "${alert.actor} is live"; AlertKind.Plan -> "Your live starts soon"
    }

    private fun show(c: Context, alert: Alert, words: String) {
        val now = System.currentTimeMillis()
        val headline = headline(alert)
        val plain = when (alert.kind) { AlertKind.Message -> "Sent you a message"; AlertKind.Comment -> "Tap to read it"; AlertKind.Live -> "Tap to watch"; AlertKind.Plan -> "Tap to set it up" }
        val b = builder(c, alert)
        if (alert.kind == AlertKind.Message) {
            val before = current(c, alert.tag)
            // A quick run of messages rings once.
            if (before != null && now - before.`when` < 20_000) b.setSilent(true)
            val chat = before?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) } ?: NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
            chat.addMessage(words.ifBlank { plain }, now, Person.Builder().setName(alert.actor).setKey(alert.actor).build())
            b.setStyle(chat).setCategory(NotificationCompat.CATEGORY_MESSAGE).addAction(replyAction(c, alert))
        } else {
            val text = words.ifBlank { plain }
            b.setContentTitle(headline).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setCategory(NotificationCompat.CATEGORY_SOCIAL)
        }
        // On a locked phone set to hide private things, only who and what.
        b.setWhen(now).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(builder(c, alert).setContentTitle(headline).setContentText(plain).build())
        post(c, alert.tag, b.build())
    }

    private fun post(c: Context, tag: String, note: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(c).notify(tag, NOTE_ID, note) }
    }

    private fun replyAction(c: Context, alert: Alert): NotificationCompat.Action {
        val intent = Intent(c, AlertReply::class.java).setAction("reply-${alert.tag}")
        alert.toMap().forEach { (k, v) -> intent.putExtra(EXTRA + k, v) }
        // Android writes the reply into this one, so it has to stay open to changes. It only ever goes to Orbit itself.
        val to = PendingIntent.getBroadcast(c, alert.tag.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return NotificationCompat.Action.Builder(null, "Reply", to).addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Message ${alert.actor}").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).setAllowGeneratedReplies(false).build()
    }

    /** Sends what was typed under an alert, and shows how that went in the same place. */
    fun replied(c: Context, intent: Intent) {
        val alert = from(intent) ?: return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty() || alert.kind != AlertKind.Message || alert.to != Session.userId(c)) return
        val answer = within(7_000) { SupabaseApi.sendMessage(c, alert.conversation!!, text) }
        val chat = current(c, alert.tag)?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) } ?: NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
        if (answer?.got != null) {
            chat.addMessage(text, System.currentTimeMillis(), null as Person?)
            within(1_500) { SupabaseApi.markConversationRead(c, alert.conversation!!) }
        // No answer in time is not the same as not sent. It may still arrive, so don't ask for it twice.
        } else chat.addMessage(if (answer == null) "Your signal is weak. Tap to check that \u201C$text\u201D was sent." else answer.refusal ?: "\u201C$text\u201D wasn't sent. Tap to try again.", System.currentTimeMillis(), Person.Builder().setName("DeenBites").build())
        post(c, alert.tag, builder(c, alert).setStyle(chat).setCategory(NotificationCompat.CATEGORY_MESSAGE).addAction(replyAction(c, alert)).setSilent(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }

    /** Takes alerts away once what they are about has been seen. */
    fun clear(c: Context, which: (tag: String) -> Boolean) {
        runCatching {
            val manager = c.getSystemService(NotificationManager::class.java)
            manager.activeNotifications.mapNotNull { it.tag }.filter { tag -> listOf("chat-", "post-", "live-").any(tag::startsWith) && which(tag) }.forEach { manager.cancel(it, NOTE_ID) }
        }
    }
}

class AlertService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        Alert.of { message.data[it] }?.let { Alerts.arrived(applicationContext, it) }
    }

    override fun onNewToken(token: String) {
        val app = applicationContext
        Alerts.load(app)
        runBlocking { withTimeoutOrNull(9_000) { Alerts.keepFresh(app) } }
    }
}

class AlertReply : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        thread(name = "alert-reply") { try { Alerts.replied(context.applicationContext, intent) } finally { done.finish() } }
    }
}

/** Turns alerts on, asking Android first where it wants to be asked. Returns what to call from a button. */
@Composable
internal fun rememberTurnOnAlerts(onBusy: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun go() {
        onBusy(true)
        scope.launch {
            val why = Alerts.turnOn(context.applicationContext)
            onBusy(false)
            Notice.show(why ?: "Alerts are on")
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        // After two refusals Android stops asking and answers no by itself. Its own settings are the only way back.
        if (yes) go() else { Alerts.notNow(context); Notice.show("Alerts are blocked for Orbit. You can allow them in your phone's settings.") }
    }
    return {
        if (Build.VERSION.SDK_INT >= 33 && !Alerts.allowed(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else if (!Alerts.allowed(context)) Alerts.systemSettings(context)
        else go()
    }
}

/** Asked once, in the Inbox, where it is clear what it is for. */
@Composable
internal fun AlertsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    AlertsAsk(busy, rememberTurnOnAlerts { busy = it }, { Alerts.notNow(context) }, modifier)
}

@Composable
internal fun AlertsAsk(busy: Boolean, onYes: () -> Unit, onNo: () -> Unit, modifier: Modifier = Modifier) {
    val c = OrbitTheme.colors
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.sheet)).background(c.ink.copy(alpha = OrbitAlpha.wash)).padding(OrbitSpace.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Icon(Ph.BellBold, null, tint = c.ink, modifier = Modifier.padding(top = 2.dp).size(20.dp))
            Column {
                Text("Know when someone writes", color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
                Text("Alerts for messages, comments, and lives by people you follow. You choose which in Settings.", color = c.muted, fontSize = OrbitType.label, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs, Alignment.End)) {
            OrbitButton("Not now", role = ButtonRole.Plain, size = ButtonSize.Small, enabled = !busy, onClick = onNo)
            OrbitButton("Turn on", role = ButtonRole.Solid, size = ButtonSize.Small, busy = busy, onClick = onYes)
        }
    }
}
