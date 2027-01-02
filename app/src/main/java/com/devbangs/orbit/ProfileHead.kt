package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One number on a profile. With [onClick] it opens the list behind it. */
internal class ProfileCount(val value: String, val label: String, val onClick: (() -> Unit)? = null)

/** The top of every profile, yours and other people's: the photo on its cover, who they are, and what you can do. Never build a second one. */
@Composable
internal fun ProfileHead(
    handle: String,
    name: String,
    photo: String,
    cover: String,
    bio: String,
    link: String,
    counts: List<ProfileCount>,
    modifier: Modifier = Modifier,
    under: String = "@$handle",
    onPhoto: (() -> Unit)? = null,
    onAddBio: (() -> Unit)? = null,
    left: @Composable () -> Unit = {},
    right: @Composable RowScope.() -> Unit = {},
    dock: @Composable () -> Unit,
) {
    val c = OrbitTheme.colors
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ProfileTop(handle, photo, cover, onPhoto)
            Column(Modifier.padding(horizontal = OrbitSpace.gutter).column(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name.ifBlank { handle }, color = c.ink, style = OrbitText.display, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    Text(under, color = c.muted, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Row(
                            Modifier.weight(1f, fill = false).height(OrbitSpace.touch).noRippleClickable(onClickLabel = "Open $link", role = Role.Button) { runCatching { opener.openUri(link) } },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)
                        ) {
                            Icon(Ph.LinkBold, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.small))
                            Text(link.substringAfter("://").trimEnd('/'), color = c.ink, style = OrbitText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (bio.isBlank() && onAddBio != null) Box(
                        Modifier.height(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onAddBio),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Add a bio", color = c.ink, style = OrbitText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1)
                    }
                }
                if (bio.isNotBlank()) Box(Modifier.padding(top = if (link.isBlank()) OrbitSpace.xs else 0.dp)) { ProfileBio(bio) }
                // On the narrowest phones, or with large text, a number that has no room goes to a second line. None is ever cut.
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.padding(bottom = OrbitSpace.xxs), horizontalArrangement = Arrangement.spacedBy(if (orbitWindow.size.width < 360.dp) OrbitSpace.xs else OrbitSpace.md, Alignment.CenterHorizontally)
                ) { counts.forEach { CountOf(it) } }
                dock()
            }
            Spacer(Modifier.height(OrbitSpace.xs))
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs), horizontalArrangement = Arrangement.SpaceBetween) {
            Box { left() }
            Row(content = right)
        }
    }
}

/** A number and what it counts, read as one phrase. */
@Composable
private fun CountOf(count: ProfileCount) {
    val c = OrbitTheme.colors
    Box(
        Modifier.height(OrbitSpace.touch).then(if (count.onClick != null) Modifier.noRippleClickable(role = Role.Button, onClick = count.onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
            Text(count.value, color = c.ink, style = OrbitText.section.merge(OrbitType.tabular), maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            Text(count.label, color = c.muted, style = OrbitText.label, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
        }
    }
}

/** The cover fading into the page, and the photo on it. Without a cover the photo starts higher, because there is no sky to leave room for. */
@Composable
private fun ProfileTop(handle: String, photo: String, cover: String, onPhoto: (() -> Unit)?) {
    val c = OrbitTheme.colors
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = clock + (if (cover.isBlank()) OrbitProfile.bare else OrbitProfile.sky) + OrbitPhoto.profile
    Box(Modifier.fillMaxWidth().height(bottom + OrbitSpace.sm)) {
        if (cover.isNotBlank()) {
            RemotePicture(cover, Modifier.fillMaxWidth().height(bottom), widest = 1280.dp)
            Box(
                Modifier.fillMaxWidth().height(bottom + 1.dp)
                    .background(Brush.verticalGradient(0f to OrbitVoid.copy(alpha = OrbitAlpha.control), 0.45f to OrbitVoid.copy(alpha = OrbitAlpha.shade), 0.6f to c.bg.copy(alpha = 0f), 1f to c.bg))
            )
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = bottom - OrbitPhoto.profile - OrbitProfile.edge).clip(CircleShape).background(c.bg).padding(OrbitProfile.edge)) {
            OrbitAvatar(handle, OrbitPhoto.profile, photo = photo, onClick = onPhoto)
        }
    }
}

/** One side of [ProfileDock]. */
internal class DockSide(val icon: ImageVector, val label: String, val word: String = label, val onClick: () -> Unit)

/**
 * What you can do on a profile, in one piece. On somebody else's, [follow] is the button in the middle, so it is under
 * either thumb. On your own there is nobody to follow and the two sides meet. Where there is no room for every word, the
 * sides keep their icons and Follow keeps its word.
 */
@Composable
internal fun ProfileDock(left: DockSide, right: DockSide, follow: DockFollow? = null, third: DockSide? = null) {
    val c = OrbitTheme.colors
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.column(OrbitFrame.buttonMax), contentAlignment = Alignment.Center) {
        val words = if (third != null) with(LocalDensity.current) {
            val widest = listOf(left, right, third).maxOf { measurer.measure(it.word, ButtonSize.Medium.text, maxLines = 1).size.width.toDp() }
            (widest + ButtonSize.Medium.icon + ButtonSize.Medium.gap + OrbitSpace.sm) * 3 <= maxWidth
        } else if (follow == null) true else with(LocalDensity.current) {
            fun wide(text: String) = measurer.measure(text, ButtonSize.Medium.text, maxLines = 1).size.width.toDp()
            val icon = ButtonSize.Medium.icon + ButtonSize.Medium.gap
            // Measured with the widest word it can say, or the bar would change under the finger that follows.
            val middle = maxOf(wide("Follow") + icon, wide("Following"), wide("Requested")) + ButtonSize.Medium.side * 2
            (maxOf(wide(left.label), wide(right.label)) + icon + OrbitSpace.sm) * 2 + middle <= maxWidth
        }
        Row(
            Modifier.fillMaxWidth().height(OrbitProfile.dock).then(if (c.isDark) Modifier else Modifier.lifted(OrbitProfile.dock / 2))
                .clip(RoundedCornerShape(OrbitRadius.pill)).background(c.raised),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Side(left, words)
            if (follow == null) Box(Modifier.width(1.dp).height(OrbitSpace.xl).background(c.line))
            else OrbitButton(
                follow.label, Modifier.width(IntrinsicSize.Max), if (follow.on) ButtonRole.Outline else ButtonRole.Signal,
                icon = if (follow.on) null else Ph.PlusBold, onClick = follow.onClick
            )
            Side(right, words)
            if (third != null) {
                Box(Modifier.width(1.dp).height(OrbitSpace.xl).background(c.line))
                Side(third, words)
            }
        }
    }
}

/** The button in the middle of [ProfileDock]. [on] once you follow them, or have asked to. */
internal class DockFollow(val label: String, val on: Boolean, val onClick: () -> Unit)

@Composable
private fun RowScope.Side(side: DockSide, words: Boolean) {
    val c = OrbitTheme.colors
    Row(
        Modifier.weight(1f).fillMaxHeight().noRippleClickable(role = Role.Button, onClick = side.onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs, Alignment.CenterHorizontally)
    ) {
        Icon(side.icon, if (words) null else side.word, tint = c.ink, modifier = Modifier.size(OrbitIcon.button))
        if (words) Text(side.word, color = c.ink, style = ButtonSize.Medium.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
