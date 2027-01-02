package com.devbangs.orbit

import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * How everything in Orbit answers to being touched, pointed at or reached with a keyboard. A press shrinks it a
 * little, a mouse over it lays a wash on it, and the keyboard's place is shown by a ring.
 */
internal object OrbitIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun hashCode() = 38
    override fun equals(other: Any?) = other === this

    private class Node(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
        private val press = Animatable(1f)
        private val hover = Animatable(0f)
        private var focused = false

        override fun onAttach() {
            coroutineScope.launch {
                var hovers = 0; var focuses = 0
                source.interactions.collect { i ->
                    when (i) {
                        is PressInteraction.Press -> launch { press.animateTo(OrbitMotion.PRESS_SCALE, OrbitMotion.micro()) }
                        is PressInteraction.Release, is PressInteraction.Cancel -> launch { press.animateTo(1f, OrbitMotion.component()) }
                        is HoverInteraction.Enter -> { hovers++; launch { hover.animateTo(1f, OrbitMotion.micro()) } }
                        is HoverInteraction.Exit -> { hovers--; if (hovers <= 0) launch { hover.animateTo(0f, OrbitMotion.component()) } }
                        is FocusInteraction.Focus -> { focuses++; focused = true; invalidateDraw() }
                        is FocusInteraction.Unfocus -> { focuses--; focused = focuses > 0; invalidateDraw() }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            // The dimmed space behind a sheet, and the sheet itself, take taps too. Nothing that size should move under a finger.
            if (size.width > 200.dp.toPx() && size.height > 200.dp.toPx()) { drawContent(); return }
            scale(press.value) { this@draw.drawContent() }
            if (hover.value <= 0f && !focused) return
            val ink = currentValueOf(LocalOrbitColors).ink
            // Buttons and chips are pills. Rows and cards have the corner of a card.
            val round = if (size.height <= 60.dp.toPx()) size.height / 2f else OrbitRadius.input.toPx()
            if (hover.value > 0f) drawRoundRect(ink.copy(alpha = OrbitAlpha.wash * hover.value), cornerRadius = CornerRadius(round))
            if (focused) {
                val line = 2.dp.toPx()
                drawRoundRect(ink, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(round - line / 2), Stroke(line))
            }
        }
    }
}

/** Every button with words on it. Say what it is for and how big, and the blueprint does the rest. */
@Composable
internal fun OrbitButton(
    label: String,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.Quiet,
    size: ButtonSize = ButtonSize.Medium,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val c = OrbitTheme.colors
    // Switched off, every button is the same quiet shape, so none of them looks like the one to press.
    val paint = if (enabled) buttonPaint(role, c) else ButtonPaint(if (role == ButtonRole.Plain) Color.Transparent else c.ink.copy(alpha = OrbitAlpha.fill), c.ink.copy(alpha = OrbitAlpha.off), Color.Transparent)
    val works = enabled && !busy
    val shape = RoundedCornerShape(OrbitRadius.pill)
    // The part you see can be shorter than the part that takes the tap.
    Box(
        modifier.heightIn(min = maxOf(size.height, OrbitSpace.touch)).noRippleClickable(enabled = works, role = Role.Button, onClick = onClick)
            .semantics { if (busy) stateDescription = "Working" },
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.then(if (size == ButtonSize.Small) Modifier else Modifier.fillMaxWidth()).height(size.height)
                .then(if (paint.lift) Modifier.lifted(size.height / 2) else Modifier).clip(shape)
                .background(paint.fill)
                .then(if (paint.edge.alpha > 0f) Modifier.border(1.dp, paint.edge, shape) else Modifier)
                .padding(horizontal = size.side),
            horizontalArrangement = Arrangement.spacedBy(size.gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (busy) OrbitBrokenRing(diameter = size.icon, color = paint.ink)
            else if (icon != null) Icon(icon, null, tint = paint.ink, modifier = Modifier.size(size.icon))
            Text(label, color = paint.ink, style = size.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Where a round button sits decides what is behind its icon. */
internal enum class DiscStyle {
    Bare, Quiet, OverVideo,
    /** The main thing to do, as an icon: send. */
    Signal,
    /** Straight on a video, with the shadow the words there have. */
    Shadowed
}

/** Every button that is only an icon. What you see may be smaller. What takes the tap is 48 or more. */
@Composable
internal fun OrbitIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    style: DiscStyle = DiscStyle.Bare,
    disc: Dp = 40.dp,
    glyph: Dp = OrbitIcon.bar,
    tint: Color = Color.Unspecified,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = OrbitTheme.colors
    val behind = when (style) {
        DiscStyle.Bare, DiscStyle.Shadowed -> Color.Transparent
        DiscStyle.Quiet -> c.ink.copy(alpha = OrbitAlpha.fill)
        DiscStyle.OverVideo -> OrbitVoid.copy(alpha = OrbitAlpha.control)
        DiscStyle.Signal -> c.signal
    }
    val ink = if (tint != Color.Unspecified) tint else when (style) {
        DiscStyle.OverVideo, DiscStyle.Shadowed -> OrbitBone
        DiscStyle.Signal -> c.onSignal
        else -> c.ink
    }
    OrbitTip(label, modifier) { place ->
        Box(
            place.size(maxOf(disc, OrbitSpace.touch)).noRippleClickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(disc).clip(CircleShape).background(behind), contentAlignment = Alignment.Center) {
                if (style == DiscStyle.Shadowed) OverVideoIcon(icon, ink, Modifier.size(glyph).semantics { contentDescription = label })
                else Icon(icon, label, tint = if (enabled) ink else ink.copy(alpha = OrbitAlpha.off), modifier = Modifier.size(glyph))
            }
        }
    }
}

/** One choice in a row of them. The chosen one has an edge the others don't, so it can be seen without colour. */
@Composable
internal fun OrbitChip(label: String, on: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val paint = choicePaint(on, OrbitTheme.colors)
    val size = ButtonSize.Small
    Box(modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClick).semantics { selected = on }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(size.height).choice(on, RoundedCornerShape(OrbitRadius.pill)).padding(horizontal = size.side),
            horizontalArrangement = Arrangement.spacedBy(size.gap, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) Icon(icon, null, tint = paint.ink, modifier = Modifier.size(size.icon))
            Text(label, color = paint.ink, style = size.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Paints one of several, chosen or not: see [choicePaint]. In places that are always dark, hand it [OrbitDarkColors]. */
internal fun Modifier.choice(on: Boolean, shape: Shape, c: OrbitColors): Modifier {
    val paint = choicePaint(on, c)
    return clip(shape).background(paint.fill).then(if (on) border(1.5.dp, paint.edge, shape) else Modifier)
}

@Composable
internal fun Modifier.choice(on: Boolean, shape: Shape): Modifier = choice(on, shape, OrbitTheme.colors)

/** Something new that was not seen yet. */
@Composable
internal fun NewDot(says: String, modifier: Modifier = Modifier) =
    Box(modifier.size(8.dp).clip(CircleShape).background(OrbitTheme.colors.signalText).semantics { contentDescription = says })

/** How many new things there are, on the corner of an icon. The same in every place and by day and night. */
@Composable
internal fun CountBadge(count: Int, most: Int = 99, modifier: Modifier = Modifier) = Box(
    modifier.defaultMinSize(minWidth = 16.dp, minHeight = 16.dp).clip(CircleShape).background(OrbitSignal), contentAlignment = Alignment.Center
) {
    Text(if (count > most) "$most+" else "$count", color = OrbitVoid, style = OrbitText.micro.merge(OrbitType.tabular), modifier = Modifier.padding(horizontal = OrbitSpace.xxs))
}

/** The soft shadow under things that stand off a light page. */
internal fun Modifier.lifted(corner: Dp): Modifier = softDropShadow(OrbitVoid.copy(alpha = OrbitAlpha.line), corner, 16.dp, 4.dp)

/**
 * Orbit's tabs. The satellite under the words travels to the one you choose and draws out like a comet on the way.
 * Used by the home filters, the Inbox and profiles, so choosing looks the same everywhere.
 */
@Composable
internal fun OrbitTabs(
    labels: List<String>,
    chosen: Int,
    modifier: Modifier = Modifier,
    text: TextStyle = OrbitText.body,
    gap: Dp = OrbitSpace.sm,
    even: Boolean = false,
    counts: List<Int> = emptyList(),
    /** For each tab, its icon when off and when on. */
    icons: List<Pair<ImageVector, ImageVector>> = emptyList(),
    onChoose: (Int) -> Unit,
) {
    val c = OrbitTheme.colors
    val middles = remember(labels.size) { mutableStateMapOf<Int, Float>() }
    val target = middles[chosen]
    val at = remember { Animatable(-1f) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (at.value < 0f) at.snapTo(target) else at.animateTo(target, tween(OrbitMotion.ROUTE_MS, easing = OrbitMotion.easeOut))
    }
    val mark = c.signalText
    Row(
        modifier.height(OrbitFrame.tab).drawBehind {
            if (at.value < 0f) return@drawBehind
            val dot = OrbitFrame.tabMark.toPx()
            val tail = (((target ?: at.value) - at.value) * 0.35f).coerceIn(-28.dp.toPx(), 28.dp.toPx())
            val y = size.height - 8.dp.toPx()
            drawLine(mark, Offset(at.value, y), Offset(at.value + tail + 0.01f, y), dot, androidx.compose.ui.graphics.StrokeCap.Round)
        },
        horizontalArrangement = if (even) Arrangement.Start else Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == chosen
            val lit by animateFloatAsState(if (on) 1f else 0f, OrbitMotion.component(), label = "tab")
            val color = lerp(c.muted, c.ink, lit)
            Box(
                Modifier.then(if (even) Modifier.weight(1f) else Modifier.defaultMinSize(minWidth = OrbitSpace.touch))
                    .height(OrbitFrame.tab)
                    .onPlaced { middles[i] = it.boundsInParent().center.x }
                    .noRippleClickable(role = Role.Tab) { onChoose(i) }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    icons.getOrNull(i)?.let { (off, full) ->
                        Icon(if (on) full else off, null, tint = color, modifier = Modifier.size(OrbitIcon.button))
                        Spacer(Modifier.width(OrbitSpace.xs))
                    }
                    Text(label, color = color, maxLines = 1, softWrap = false, style = text.copy(fontWeight = FontWeight.SemiBold))
                    val count = counts.getOrElse(i) { 0 }
                    if (count > 0) Text(if (count > 99) "99+" else "$count", color = color, style = OrbitText.micro.merge(OrbitType.tabular), modifier = Modifier.padding(start = OrbitSpace.xxs))
                }
            }
        }
    }
}

/** Under every word on a video. Close and soft, and the same size on every screen. */
@Composable
internal fun overVideoShadow(): Shadow = with(LocalDensity.current) { remember(density) { Shadow(OrbitVoid.copy(alpha = OrbitAlpha.control), Offset(0f, 0.75.dp.toPx()), 3.dp.toPx()) } }

/** The top of a screen you opened: the way back, its name, and what else you can do here. */
@Composable
internal fun OrbitTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(start = if (onBack == null) OrbitSpace.gutter else OrbitSpace.xs, end = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) OrbitIconButton(Ph.ArrowLeftBold, "Back", onClick = onBack)
        Text(
            title, color = OrbitTheme.colors.ink, style = if (onBack == null) OrbitText.display else OrbitText.section, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else OrbitSpace.xs).semantics { heading() }
        )
        actions()
    }
}

/** A person: their photo, or the first letter of their name until there is one. */
@Composable
internal fun OrbitAvatar(handle: String, size: Dp, modifier: Modifier = Modifier, photo: String? = null, onClick: (() -> Unit)? = null) {
    val c = OrbitTheme.colors
    Box(
        modifier.size(size).clip(CircleShape).background(c.ink.copy(alpha = OrbitAlpha.fill))
            .then(if (onClick != null) Modifier.noRippleClickable(onClickLabel = "Open $handle", role = Role.Button, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = c.ink,
            style = if (size >= OrbitPhoto.profile) OrbitText.display else if (size >= OrbitPhoto.large) OrbitText.section else OrbitText.label
        )
        if (photo == null) AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
        else if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize().clip(CircleShape))
    }
}

/** The one field Orbit types in. It grows with what is written, up to [lines]. */
@Composable
internal fun OrbitField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    lines: Int = 1,
    /** How many lines it has room for before anything is written. */
    minLines: Int = 1,
    options: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = OrbitTheme.colors
    BasicTextField(
        value = value, onValueChange = onValue, singleLine = lines == 1, maxLines = lines, minLines = minLines, cursorBrush = SolidColor(c.ink),
        textStyle = OrbitText.body.copy(color = c.ink), keyboardOptions = options, keyboardActions = actions,
        modifier = modifier.semantics { contentDescription = hint },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = OrbitFrame.field).clip(RoundedCornerShape(OrbitFrame.field / 2)).background(c.ink.copy(alpha = OrbitAlpha.fill))
                    .padding(start = OrbitSpace.md, end = if (trailing == null) OrbitSpace.md else OrbitSpace.xxs),
                verticalAlignment = if (minLines > 1) Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
            ) {
                if (icon != null) Icon(icon, null, tint = c.muted, modifier = Modifier.size(OrbitIcon.button))
                Box(Modifier.weight(1f).padding(vertical = OrbitSpace.sm), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, color = c.muted, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                trailing?.invoke()
            }
        }
    )
}

/** The bar at the top of a sheet that says it can be pulled. */
@Composable
internal fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(OrbitSpace.lg), contentAlignment = Alignment.Center) {
        Box(Modifier.size(OrbitFrame.sheetHandleWidth, OrbitFrame.sheetHandleHeight).clip(CircleShape).background(OrbitTheme.colors.ink.copy(alpha = OrbitAlpha.edge)))
    }
}

/** Keeps words and buttons at a width people can use on a wide screen, in the middle of it. */
internal fun Modifier.column(max: Dp = OrbitFrame.columnMax): Modifier = widthIn(max = max).fillMaxWidth()

/**
 * Orbit's ring with something in the middle of it. It stands on screens that have nothing to show yet, in the same
 * proportions as the Create button.
 */
@Composable
internal fun OrbitEmblem(icon: ImageVector, modifier: Modifier = Modifier, diameter: Dp = 96.dp) {
    val c = OrbitTheme.colors
    Box(
        modifier.size(diameter).drawBehind {
            val line = 2.dp.toPx()
            val radius = (size.minDimension - line) / 2f - 4.dp.toPx()
            drawCircle(c.ink.copy(alpha = OrbitAlpha.edge), radius, style = Stroke(line))
            val (x, y) = orbitCreateSatelliteOffset(radius)
            val at = Offset(center.x + x, center.y + y)
            drawCircle(c.bg, 9.dp.toPx(), at)
            drawCircle(c.signalText, 5.dp.toPx(), at)
        },
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = c.ink, modifier = Modifier.size(diameter / 3)) }
}

/**
 * Keeps a whole page clear of the clock, the phone's buttons and the keyboard. Every page asks for it itself, because not
 * all of them open inside [OrbitShell]. Where something around it has already made that room, this adds nothing.
 */
@Composable
internal fun Modifier.clearOfEdges(): Modifier = windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))

/**
 * A question, the field its answer goes in and the button that sends it. While somebody types they stay together above
 * the keyboard, so nobody has to put the keyboard away to find the button.
 */
@Composable
internal fun AnswerArea(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val bring = remember { BringIntoViewRequester() }
    var typing by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    LaunchedEffect(typing) {
        // The keyboard slides in over a few frames, and only where it stops counts.
        if (typing) snapshotFlow { keyboard.getBottom(density) }.collectLatest { delay(OrbitMotion.MICRO_MS.toLong()); bring.bringIntoView() }
    }
    Column(modifier.fillMaxWidth().bringIntoViewRequester(bring).onFocusChanged { typing = it.hasFocus }.padding(bottom = OrbitSpace.sm), verticalArrangement = Arrangement.spacedBy(OrbitSpace.md), content = content)
}

/**
 * An icon straight on a video. Two darker copies lie under it, one a little larger and one a little lower, so it can be
 * seen on a white wall too. A real blur would cost a cheap phone too much, five times on every page.
 */
@Composable
internal fun OverVideoIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    val picture = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    Box(modifier.drawBehind {
        fun copy(color: Color) = with(picture) { draw(size, colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color)) }
        scale(1.1f) { copy(OrbitVoid.copy(alpha = OrbitAlpha.shade)) }
        translate(top = 1.dp.toPx()) { copy(OrbitVoid.copy(alpha = OrbitAlpha.off)) }
        copy(tint)
    })
}
