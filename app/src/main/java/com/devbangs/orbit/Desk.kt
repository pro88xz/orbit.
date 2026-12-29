package com.devbangs.orbit

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Orbit on a desk: a keyboard, a mouse, more than one window. A phone never needs any of it, and none of it changes how
 * Orbit looks on one.
 */

/** What the keyboard, and the buttons on the small window, can ask of the video on screen. */
internal interface FeedControls {
    fun move(by: Int)
    fun toggle()
    fun seek(byMs: Long)
    fun like()
    fun comments()
    val playing: Boolean
}

internal object OrbitKeys {
    /** What a key does here, or null when it isn't Orbit's. Fields see every key first, so nothing is taken from typing. */
    fun action(code: Int, ctrl: Boolean, onVideo: Boolean): String? = when {
        ctrl && code == KeyEvent.KEYCODE_F || !ctrl && code == KeyEvent.KEYCODE_SLASH || code == KeyEvent.KEYCODE_SEARCH -> "search"
        ctrl && code == KeyEvent.KEYCODE_N -> "create"
        ctrl && code == KeyEvent.KEYCODE_COMMA -> "settings"
        ctrl && code in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_4 -> "place${code - KeyEvent.KEYCODE_1}"
        code == KeyEvent.KEYCODE_ESCAPE -> "back"
        code == KeyEvent.KEYCODE_F11 -> "fill"
        ctrl || !onVideo -> null
        code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_K || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "toggle"
        code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_PAGE_DOWN || code == KeyEvent.KEYCODE_MEDIA_NEXT -> "next"
        code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "previous"
        code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "forward"
        code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND -> "rewind"
        code == KeyEvent.KEYCODE_L -> "like"
        code == KeyEvent.KEYCODE_C -> "comments"
        else -> null
    }

    fun press(activity: ComponentActivity, state: OrbitState, code: Int, event: KeyEvent): Boolean {
        val feed = state.controls?.takeIf { state.commentsFor == null }
        val what = action(code, event.isCtrlPressed, feed != null) ?: return false
        when (what) {
            "search" -> state.searchOpen = true
            "create" -> state.createOpen = true
            "settings" -> state.settingsOpen = true
            "back" -> if (state.openRoutes().size > 1 || state.commentsFor != null || state.inboxChatOpen || state.authOpen || state.editingProfile) activity.onBackPressedDispatcher.onBackPressed() else return false
            "fill" -> Windows.fill(activity)
            "toggle" -> feed?.toggle()
            "next" -> feed?.move(1)
            "previous" -> feed?.move(-1)
            "forward" -> feed?.seek(5_000)
            "rewind" -> feed?.seek(-5_000)
            "like" -> feed?.like()
            "comments" -> feed?.comments()
            else -> state.go(what.removePrefix("place").toInt())
        }
        return true
    }

    /** For the list Android shows when somebody asks which keys an app knows. */
    fun help(): List<KeyboardShortcutGroup> = listOf(
        KeyboardShortcutGroup("Watching", listOf(
            KeyboardShortcutInfo("Play or pause", KeyEvent.KEYCODE_SPACE, 0), KeyboardShortcutInfo("Next video", KeyEvent.KEYCODE_DPAD_DOWN, 0), KeyboardShortcutInfo("Last video", KeyEvent.KEYCODE_DPAD_UP, 0),
            KeyboardShortcutInfo("Forward 5 seconds", KeyEvent.KEYCODE_DPAD_RIGHT, 0), KeyboardShortcutInfo("Back 5 seconds", KeyEvent.KEYCODE_DPAD_LEFT, 0),
            KeyboardShortcutInfo("Like", KeyEvent.KEYCODE_L, 0), KeyboardShortcutInfo("Comments", KeyEvent.KEYCODE_C, 0)
        )),
        KeyboardShortcutGroup("Getting around", listOf(
            KeyboardShortcutInfo("Search", KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON), KeyboardShortcutInfo("Create", KeyEvent.KEYCODE_N, KeyEvent.META_CTRL_ON), KeyboardShortcutInfo("Settings", KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON),
            KeyboardShortcutInfo("Home", KeyEvent.KEYCODE_1, KeyEvent.META_CTRL_ON), KeyboardShortcutInfo("Friends", KeyEvent.KEYCODE_2, KeyEvent.META_CTRL_ON),
            KeyboardShortcutInfo("Inbox", KeyEvent.KEYCODE_3, KeyEvent.META_CTRL_ON), KeyboardShortcutInfo("You", KeyEvent.KEYCODE_4, KeyEvent.META_CTRL_ON), KeyboardShortcutInfo("Close", KeyEvent.KEYCODE_ESCAPE, 0)
        ))
    )
}

/** More than one window, a full one, and a small one that floats. */
internal object Windows {
    private const val ACTION = "com.devbangs.orbit.FLOAT"
    private const val LIVE_SOUND = 4

    fun canFloat(c: Context): Boolean = Build.VERSION.SDK_INT >= 26 && c.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** Leaves a split screen or a desktop window for the whole screen. Android asks for this to come from a tap or a key. */
    fun fill(activity: Activity) {
        if (Build.VERSION.SDK_INT < 34) return
        val ask = if (activity.isInMultiWindowMode) Activity.FULLSCREEN_MODE_REQUEST_ENTER else Activity.FULLSCREEN_MODE_REQUEST_EXIT
        runCatching { activity.requestFullscreenMode(ask, null) }
    }

    /** A second Orbit beside this one, to watch in one and write in the other. */
    fun another(activity: Activity) {
        activity.startActivity(Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))
    }

    @RequiresApi(26)
    private fun look(activity: Activity, playing: Boolean): PictureInPictureParams {
        fun button(icon: Int, name: String, code: Int) = RemoteAction(
            Icon.createWithResource(activity, icon), name, name,
            PendingIntent.getBroadcast(activity, code, Intent(ACTION).setPackage(activity.packageName).putExtra("do", code), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
        return PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).setActions(listOf(
            button(R.drawable.ic_float_back, "Last video", 1),
            if (playing) button(R.drawable.ic_float_pause, "Pause", 2) else button(R.drawable.ic_float_play, "Play", 2),
            button(R.drawable.ic_float_next, "Next video", 3)
        )).build()
    }

    /** A live can't be paused or skipped, only silenced. */
    @RequiresApi(26)
    private fun look(activity: Activity, live: LiveFloat): PictureInPictureParams {
        val name = if (live.sound) "Turn sound off" else "Turn sound on"
        val button = RemoteAction(
            Icon.createWithResource(activity, if (live.sound) R.drawable.ic_float_sound else R.drawable.ic_float_silent), name, name,
            PendingIntent.getBroadcast(activity, LIVE_SOUND, Intent(ACTION).setPackage(activity.packageName).putExtra("do", LIVE_SOUND), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        )
        return PictureInPictureParams.Builder().setAspectRatio(Rational(9, 16)).setActions(listOf(button)).also { if (Build.VERSION.SDK_INT >= 31) it.setAutoEnterEnabled(live.auto) }.build()
    }

    fun floatLive(activity: Activity, live: LiveFloat) {
        if (Build.VERSION.SDK_INT >= 26 && canFloat(activity)) runCatching { activity.enterPictureInPictureMode(look(activity, live)) }
    }

    fun float(activity: Activity, playing: Boolean) {
        if (Build.VERSION.SDK_INT >= 26 && canFloat(activity)) runCatching { activity.enterPictureInPictureMode(look(activity, playing)) }
    }

    private var autoSet = false

    /** Keeps the small window's buttons working and showing the truth, for as long as there is one. */
    @Composable
    fun Floating(state: OrbitState) {
        val activity = LocalContext.current as? ComponentActivity ?: return
        DisposableEffect(activity) {
            val changed = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { state.floating = it.isInPictureInPictureMode }
            activity.addOnPictureInPictureModeChangedListener(changed)
            val buttons = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.getIntExtra("do", 0)) { 1 -> state.controls?.move(-1); 2 -> state.controls?.toggle(); 3 -> state.controls?.move(1); LIVE_SOUND -> state.liveFloat?.onSound?.invoke() }
                }
            }
            ContextCompat.registerReceiver(activity, buttons, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            onDispose { activity.removeOnPictureInPictureModeChangedListener(changed); activity.unregisterReceiver(buttons) }
        }
        val playing = state.controls?.playing == true
        val live = state.liveFloat
        LaunchedEffect(state.floating, playing, live) {
            if (Build.VERSION.SDK_INT < 26 || !canFloat(activity)) return@LaunchedEffect
            // Set again when a live is over, or leaving Orbit from anywhere would still open the small window.
            if (state.floating || live != null || autoSet) runCatching { activity.setPictureInPictureParams(if (live != null) look(activity, live) else look(activity, playing)) }
            autoSet = live?.auto == true
        }
        // Before Android 12 nobody opens it by themselves when somebody leaves.
        if (Build.VERSION.SDK_INT in 26..30) DisposableEffect(activity) {
            val left = Runnable { state.liveFloat?.takeIf { it.auto }?.let { floatLive(activity, it) } }
            activity.addOnUserLeaveHintListener(left)
            onDispose { activity.removeOnUserLeaveHintListener(left) }
        }
    }
}

/** A video dragged in from another app opens in the editor, like one picked from the gallery. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.takesVideos(state: OrbitState): Modifier {
    val activity = LocalContext.current as? ComponentActivity ?: return this
    val target = remember(activity, state) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val drag = event.toAndroidDragEvent()
                val video = drag.clipData?.let { clip -> (0 until clip.itemCount).firstNotNullOfOrNull { clip.getItemAt(it).uri } } ?: return false
                if (Auth.email(activity) == null) { state.promptSignIn("Sign in to share a video"); return true }
                val leave = activity.requestDragAndDropPermissions(drag)
                state.scope?.launch {
                    // Copied now: the right to read it ends with this window, and people edit for longer than that.
                    val copy = withContext(Dispatchers.IO) {
                        runCatching { File(activity.cacheDir, "dropped-${System.currentTimeMillis()}.mp4").also { f -> activity.contentResolver.openInputStream(video)!!.use { i -> f.outputStream().use { i.copyTo(it) } } } }.getOrNull()
                    }
                    leave?.release()
                    if (copy == null) Notice.show("Couldn't open that video") else { state.createOpen = true; state.startEditing(Uri.fromFile(copy)) }
                }
                return true
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { it.mimeTypes().any { type -> type.startsWith("video/") } }, target = target)
}

/** The other mouse button opens what holding a finger down opens. */
@Composable
internal fun Modifier.rightClick(action: (() -> Unit)?): Modifier {
    val now by rememberUpdatedState(action)
    if (action == null) return this
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { e.changes.forEach { it.consume() }; now?.invoke() }
            }
        }
    }
}

/** A mark at the edge that says how far down you are. It shows for a mouse wheel or a trackpad, and never for a finger. */
@Composable
private fun Modifier.scrollMark(where: () -> Pair<Float, Float>?): Modifier {
    var turns by remember { mutableIntStateOf(0) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(turns) { if (turns > 0) { on = true; delay(900); on = false } }
    val shown by animateFloatAsState(if (on) 1f else 0f, tween(OrbitMotion.COMPONENT_MS), label = "scrollMark")
    val ink = OrbitTheme.colors.ink
    return pointerInput(Unit) {
        awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Scroll) turns++ }
    }.drawWithContent {
        drawContent()
        if (shown <= 0f) return@drawWithContent
        val (from, share) = where() ?: return@drawWithContent
        val tall = (size.height * share).coerceAtLeast(32.dp.toPx())
        val wide = 6.dp.toPx()
        drawRoundRect(ink.copy(alpha = OrbitAlpha.off * shown), Offset(size.width - wide - 2.dp.toPx(), (size.height - tall) * from), Size(wide, tall), CornerRadius(wide / 2))
    }
}

/** From how far down (0 to 1) and how much of it is on screen, or null when all of it is. */
internal fun scrollPlace(first: Int, seen: Int, total: Int): Pair<Float, Float>? =
    if (total <= 0 || seen >= total) null else (first.toFloat() / (total - seen)).coerceIn(0f, 1f) to (seen.toFloat() / total).coerceIn(0.05f, 1f)

@Composable internal fun Modifier.scrollMark(state: LazyListState): Modifier = scrollMark { scrollPlace(state.firstVisibleItemIndex, state.layoutInfo.visibleItemsInfo.size, state.layoutInfo.totalItemsCount) }
@Composable internal fun Modifier.scrollMark(state: LazyGridState): Modifier = scrollMark { scrollPlace(state.firstVisibleItemIndex, state.layoutInfo.visibleItemsInfo.size, state.layoutInfo.totalItemsCount) }
