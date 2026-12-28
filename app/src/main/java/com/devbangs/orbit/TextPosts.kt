package com.devbangs.orbit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Draws a text post. The words stay clear of the feed's tabs above, its buttons on the right, the name and caption
 * below, and the slice of each side that tall phones cut off. The stage is always Void, so all of those can be read.
 */
internal object PostPainter {
    const val LEFT = 0.10f
    const val RIGHT = 0.80f
    const val TOP = 0.17f
    const val BOTTOM = 0.74f
    private const val BIGGEST = 0.125f
    private const val SMALLEST = 0.042f
    private const val PAD = 0.055f

    private class Fit(val layout: StaticLayout, val size: Float)

    private fun lay(post: TextPost, w: Float, size: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * w
            typeface = Typeface.DEFAULT_BOLD
            color = (if (post.card == TextCard.Light) OrbitVoid else OrbitBone).toArgb()
        }
        val room = ((RIGHT - LEFT - if (post.card == TextCard.Light) 2 * PAD else 0f) * w).toInt()
        return StaticLayout.Builder.obtain(post.text, 0, post.text.length, paint, room)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(0f, 1.1f).build()
    }

    private fun roomBelow(post: TextPost, w: Float, h: Float) = (BOTTOM - TOP) * h - if (post.card == TextCard.Light) 2 * PAD * w else 0f

    /** The largest letters that fit without breaking a word in two. */
    private fun fit(post: TextPost, w: Float, h: Float): Fit {
        val room = roomBelow(post, w, h)
        var size = BIGGEST
        while (true) {
            val layout = lay(post, w, size)
            val longest = post.text.split(Regex("\\s+")).maxOfOrNull { layout.paint.measureText(it) } ?: 0f
            if ((layout.height <= room && longest <= layout.width) || size <= SMALLEST) return Fit(layout, size)
            size = maxOf(size * 0.94f, SMALLEST)
        }
    }

    /** Whether there is room for these words at a size people can read. */
    fun fits(post: TextPost): Boolean = lay(post, 1080f, SMALLEST).height <= roomBelow(post, 1080f, 1920f)

    /** The edges of the words or their card, as shares of the picture: left, top, right, bottom. */
    fun bounds(post: TextPost, w: Float, h: Float): RectF {
        val pad = if (post.card == TextCard.Light) PAD * w else 0f
        val tall = fit(post, w, h).layout.height + 2 * pad
        val top = (TOP + BOTTOM) / 2 * h - tall / 2
        return RectF(LEFT, top / h, RIGHT, (top + tall) / h)
    }

    fun draw(canvas: Canvas, w: Float, h: Float, post: TextPost) {
        canvas.drawColor(OrbitVoid.toArgb())
        val layout = fit(post, w, h).layout
        val edge = bounds(post, w, h)
        val pad = if (post.card == TextCard.Light) PAD * w else 0f
        if (post.card == TextCard.Light) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = OrbitBone.toArgb() }
            canvas.drawRoundRect(RectF(edge.left * w, edge.top * h, edge.right * w, edge.bottom * h), w * 0.045f, w * 0.045f, fill)
        }
        canvas.save()
        canvas.translate(edge.left * w + pad, edge.top * h + pad)
        layout.draw(canvas)
        canvas.restore()
    }
}

/** Writing a post without filming anything. Next turns the words into a short video and opens the screen that posts it. */
@Composable
internal fun TextPostScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val before = remember { state.words }
    var post by remember { mutableStateOf(before ?: TextPost()) }
    var making by remember { mutableStateOf<Float?>(null) }
    var leaving by remember { mutableStateOf(false) }
    fun back() {
        when {
            // Opened from a draft, there is a post to go back to.
            state.openDraft != null -> state.writingPost = false
            post.text.isBlank() -> state.dropPicked()
            else -> leaving = true
        }
    }
    BackHandler { back() }
    KeepAwake(making != null)
    TextPostPage(
        post, making, onPost = { post = it }, onBack = ::back,
        onNext = {
            val said = post.copy(text = post.text.trim())
            if (said == before && state.pickedVideo != null) state.writingPost = false
            else if (making == null) {
                keyboard?.hide()
                making = 0f
                scope.launch {
                    try {
                        val file = VideoMaker.still(context.applicationContext, said.seconds, { canvas, w, h -> PostPainter.draw(canvas, w, h, said) }) { making = it }
                        state.useWords(said, file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Notice.show("Couldn't make this post on this phone. Your words are still here.")
                    }
                    making = null
                }
            }
        }
    )
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, containerColor = OrbitVoid,
        title = { Text("Leave without posting?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = { Text("What you wrote here goes.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body) },
        confirmButton = { TextButton(onClick = { leaving = false; state.dropPicked() }) { Text("Leave", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep writing", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}

@Composable
internal fun TextPostPage(post: TextPost, making: Float?, onPost: (TextPost) -> Unit, onBack: () -> Unit, onNext: () -> Unit) {
    val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf(TextFieldValue(post.text, TextRange(post.text.length))) }
    val ready = post.text.isNotBlank() && making == null
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = OrbitSpace.xxs, end = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Ph.ArrowLeftBold, "Back", tint = OrbitBone, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(if (ready) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.line))
                    .noRippleClickable(enabled = ready, role = Role.Button, onClick = onNext).padding(horizontal = OrbitSpace.lg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    making?.let { "Making it ${(it * 100).toInt()}%" } ?: "Next", color = if (ready) OrbitVoid else OrbitBone.copy(alpha = OrbitAlpha.muted),
                    fontSize = OrbitType.body, fontWeight = FontWeight.Bold, style = OrbitType.tabular
                )
            }
        }
        val light = post.card == TextCard.Light
        val ink = if (light) OrbitVoid else OrbitBone
        val shape = RoundedCornerShape(OrbitRadius.sheet)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs).clip(shape)
                .background(if (light) OrbitBone else OrbitVoid).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.line), shape)
                .noRippleClickable { focus.requestFocus() },
            contentAlignment = Alignment.CenterStart
        ) {
            val size = when { post.text.length <= 60 -> 34.sp; post.text.length <= 140 -> 26.sp; else -> 21.sp }
            BasicTextField(
                typed, {
                    val next = post.copy(text = it.text)
                    // Taking words out is always allowed. Adding stops when they would no longer be readable.
                    if (making == null && (it.text.length < post.text.length || it.text == post.text || (it.text.length <= TextPost.MAX_LENGTH && PostPainter.fits(next)))) {
                        typed = it
                        onPost(next)
                    }
                }, cursorBrush = SolidColor(ink),
                textStyle = TextStyle(color = ink, fontSize = size, lineHeight = size * 1.2f, fontWeight = FontWeight.Bold),
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(OrbitSpace.xl).focusRequester(focus),
                decorationBox = { field -> Box { if (post.text.isEmpty()) Text("Say something", color = ink.copy(alpha = OrbitAlpha.muted), fontSize = size, fontWeight = FontWeight.Bold); field() } }
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            listOf(TextCard.Dark to "Dark", TextCard.Light to "Light").forEach { (card, label) ->
                val on = card == post.card
                Text(
                    label, color = if (on) OrbitVoid else OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.fill))
                        .noRippleClickable(enabled = making == null && PostPainter.fits(post.copy(card = card)), role = Role.RadioButton) { onPost(post.copy(card = card)) }
                        .padding(horizontal = OrbitSpace.md, vertical = 13.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Text("${post.text.length}/${TextPost.MAX_LENGTH}", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.label, style = OrbitType.tabular)
        }
    }
}
