package com.devbangs.orbit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tap handler with no grey Material rectangle. Use this on custom chips, rows, icons, and cards. It still answers: see
 * [OrbitIndication] for the press, the mouse and the keyboard.
 */
@Composable
internal fun Modifier.noRippleClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = clickable(
    // Left out on purpose: Compose then builds the parts that watch a press only when there is one.
    interactionSource = null,
    indication = OrbitIndication,
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = onClick
)

/** For the empty space around something, where a wash or a ring would have nothing to sit on. */
@Composable
internal fun Modifier.noFeedbackClickable(label: String, onClick: () -> Unit): Modifier =
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = label, onClick = onClick)

/** A row that is a switch. Says so to people who listen to the screen. */
@Composable
internal fun Modifier.noRippleToggleable(on: Boolean, onClick: () -> Unit): Modifier = toggleable(
    value = on, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = { onClick() }
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.noRippleCombinedClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = rightClick(onLongClick).combinedClickable(
    // Left out on purpose: Compose then builds the parts that watch a press only when there is one.
    interactionSource = null,
    indication = OrbitIndication,
    enabled = enabled,
    onClickLabel = onClickLabel,
    onLongClick = onLongClick,
    onClick = onClick
)

/**
 * Says what an icon does when a mouse rests on it. Only built where there is a mouse, because every icon has one of
 * these. With [always] a finger can hold it down on a phone too.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun OrbitTip(label: String, modifier: Modifier = Modifier, always: Boolean = false, content: @Composable (Modifier) -> Unit) {
    if (!always && !orbitWindow.mouse) return content(modifier)
    // Where something stands is for whatever is outermost to know, and Google's label puts boxes of its own around the
    // button. Without this one the search icon lay on the wordmark on every phone that says it has a mouse.
    androidx.compose.foundation.layout.Box(modifier, propagateMinConstraints = true) {
        androidx.compose.material3.TooltipBox(
            positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Below),
            tooltip = {
                androidx.compose.material3.Text(
                    label, color = OrbitTheme.colors.onAccent, style = OrbitText.meta,
                    modifier = Modifier.background(OrbitTheme.colors.accent, androidx.compose.foundation.shape.RoundedCornerShape(OrbitRadius.compact)).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs)
                )
            },
            state = androidx.compose.material3.rememberTooltipState(),
            focusable = false,
            content = { content(Modifier) }
        )
    }
}

/** Width / height of the cropped locked-in wordmark, including the Signal i-dot. */
internal const val ORBIT_WORDMARK_ASPECT = 2.11063f
/** How far down the wordmark the line is that its letters stand on. The satellite makes its middle useless for that. */
internal const val ORBIT_WORDMARK_BASE = 0.9667f

/**
 * The locked-in orbit wordmark. Dark surfaces use Bone letters; light surfaces use Void letters.
 * The i-dot stays Signal Lime in both themes.
 */
@Composable
internal fun OrbitWordmark(
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    onDark: Boolean = OrbitTheme.colors.isDark
) {
    Image(
        painter = painterResource(if (onDark) R.drawable.ic_orbit_wordmark else R.drawable.ic_orbit_wordmark_ink),
        contentDescription = "orbit",
        modifier = modifier.height(height).width(height * ORBIT_WORDMARK_ASPECT)
    )
}

/** Keeps the screen on while [on], for work someone is watching and waiting for. */
@Composable
internal fun KeepAwake(on: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
