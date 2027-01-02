package com.devbangs.orbit

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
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
/**
 * Nalipo's mark: the app's icon, cut the way the phone cuts it, so it is the same picture as on the home screen and on
 * Google Play. [name] is spoken unless the word already stands beside it.
 */
@Composable
internal fun NalipoMark(size: Dp = 64.dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(size / 4), name: String? = stringResource(R.string.login_mark)) = Box(
    modifier.size(size).clip(shape).background(colorResource(R.color.ic_launcher_background)), contentAlignment = Alignment.Center
) {
    // An icon's drawing is half as large again as what shows of it.
    Image(painterResource(R.drawable.ic_launcher_foreground), name, Modifier.requiredSize(size * 1.5f))
}

/** The mark with the name beside it. */
@Composable
internal fun NalipoName(modifier: Modifier = Modifier, mark: Dp = 36.dp, color: Color = OrbitTheme.colors.ink) = Row(
    modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
) {
    NalipoMark(mark, name = null)
    Text(stringResource(R.string.app_name), color = color, style = OrbitText.title, maxLines = 1, softWrap = false)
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
