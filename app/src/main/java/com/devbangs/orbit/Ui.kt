package com.devbangs.orbit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Tap handler with no grey Material rectangle. Use this on custom chips, rows, icons, and cards. */
@Composable
internal fun Modifier.noRippleClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onClick: () -> Unit
): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    enabled = enabled,
    onClickLabel = onClickLabel,
    role = role,
    onClick = onClick
)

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
): Modifier = combinedClickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    enabled = enabled,
    onClickLabel = onClickLabel,
    onLongClick = onLongClick,
    onClick = onClick
)

/** Width / height of the cropped locked-in wordmark, including the Signal i-dot. */
internal const val ORBIT_WORDMARK_ASPECT = 2.11063f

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
