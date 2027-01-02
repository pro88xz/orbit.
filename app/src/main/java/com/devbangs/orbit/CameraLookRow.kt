package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The camera's bottom row: the gallery, the looks around the shutter, and once something is filmed the two buttons that take
 * the last clip away or finish. The name of a look shows for a moment in a line that is always there, so nothing jumps.
 */
@Composable
internal fun CameraShutterRow(
    pick: CameraLookPick, look: CameraLook, offers: Boolean, isPhoto: Boolean, recording: Boolean, started: Boolean, progress: Float, busy: Boolean,
    onLook: (CameraLook) -> Unit, onShutter: () -> Unit, onUndo: () -> Unit, onDone: () -> Unit, gallery: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    fun pressed(then: () -> Unit) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); then() }
    var named by remember { mutableStateOf<CameraLook?>(null) }
    val worn = if (offers) look else CameraLook.None
    Box(Modifier.heightIn(min = OrbitSpace.xl), contentAlignment = Alignment.Center) {
        named?.let { Text(stringResource(it.label), color = OrbitBone, style = OrbitText.label.merge(OverPicture)) }
    }
    LaunchedEffect(named) { if (named != null) { delay(1400); named = null } }
    val ring: @Composable () -> Unit = {
        ShutterRing(isPhoto = isPhoto, recording = recording, paused = started && !recording && !isPhoto, progress = progress, look = worn) { pressed(onShutter) }
    }
    if (busy) ring() else Box(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.md), contentAlignment = Alignment.Center) {
        CameraLookRow(pick, worn, onSelect = { onLook(it); named = it }, shows = offers, shutter = ring)
        Box(Modifier.align(Alignment.CenterStart)) {
            if (started) SessionSideButton(OrbitVoid.copy(alpha = OrbitAlpha.control), OrbitBone.copy(alpha = OrbitAlpha.edge), { pressed(onUndo) }) {
                Icon(Ph.BackspaceBold, if (isPhoto) "Leave out the last photo" else "Delete last clip", tint = OrbitBone, modifier = Modifier.size(22.dp))
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                gallery()
                Spacer(Modifier.height(OrbitSpace.xxs))
                Text("Upload", color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.Medium, style = OverPicture)
            }
        }
        if (started) Box(Modifier.align(Alignment.CenterEnd)) {
            SessionSideButton(OrbitSignal, Color.Transparent, { pressed(onDone) }) { Icon(Ph.CheckBold, if (isPhoto) "Use these photos" else "Finish recording", tint = OrbitVoid, modifier = Modifier.size(26.dp)) }
        }
    }
}

/**
 * Looks sit on the shutter row. The centre slot is the shutter itself: whichever look rests there is the one that is on,
 * and the others wait as smaller bubbles to the left and right. A swipe or a tap on a side bubble brings that look in.
 */
@Composable
internal fun CameraLookRow(
    pick: CameraLookPick,
    selected: CameraLook,
    onSelect: (CameraLook) -> Unit,
    /** Only the shutter, when there is nothing to choose. */
    shows: Boolean = true,
    shutter: @Composable () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val list = rememberLazyListState()
    val index = CameraLook.pack.indexOf(selected).coerceAtLeast(0)
    // As wide as the ring while it records, when it is a fifth larger.
    val shutterSlot = OrbitShutter.ring * 1.2f
    val snap = rememberSnapFlingBehavior(list)
    LaunchedEffect(index) { list.animateScrollToItem(index) }
    // A thumb rests on the shutter, so a swipe may start there too.
    val overShutter = remember { MutableInteractionSource() }
    val onRow by list.interactionSource.collectIsDraggedAsState()
    val onShutter by overShutter.collectIsDraggedAsState()
    val dragged = onRow || onShutter
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) swiped = true }
    LaunchedEffect(list.isScrollInProgress, dragged) {
        if (!swiped || dragged || list.isScrollInProgress) return@LaunchedEffect
        swiped = false
        val info = list.layoutInfo
        val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
        val rest = info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) } ?: return@LaunchedEffect
        val look = CameraLook.pack.getOrNull(rest.index) ?: return@LaunchedEffect
        if (look != selected) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pick.select(look)
            onSelect(look)
        }
    }
    /** How much of a look is in view. It fades as it leaves, so none is ever cut by the button beside it. */
    fun inView(item: Int): Float {
        val info = list.layoutInfo
        val at = info.visibleItemsInfo.firstOrNull { it.index == item } ?: return 0f
        val from = maxOf(at.offset, info.viewportStartOffset); val to = minOf(at.offset + at.size, info.viewportEndOffset)
        return ((to - from).toFloat() / at.size).coerceIn(0f, 1f)
    }
    // The room between the two buttons at the sides is the row's own.
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = OrbitShutter.side + OrbitSpace.xxs).height(shutterSlot), contentAlignment = Alignment.Center) {
        // On a narrow phone the looks get smaller, so that the one at each side is always there whole.
        val room = ((maxWidth - shutterSlot) / 2).coerceAtLeast(0.dp)
        val slot = room.coerceIn(36.dp, OrbitSpace.touch)
        if (shows) LazyRow(
            Modifier.fillMaxWidth().height(shutterSlot),
            state = list,
            flingBehavior = snap,
            contentPadding = PaddingValues(horizontal = room),
            horizontalArrangement = Arrangement.spacedBy((room - slot).coerceIn(0.dp, OrbitSpace.xs)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(CameraLook.pack, key = { _, look -> look.id }) { place, look ->
                val on = look == selected
                val spoken = stringResource(look.spoken)
                Box(
                    Modifier.width(if (on) shutterSlot else slot).height(shutterSlot),
                    contentAlignment = Alignment.Center
                ) {
                    if (!on) {
                        Box(
                            Modifier.size(slot, OrbitSpace.touch).graphicsLayer { alpha = inView(place).let { it * it } }
                                .noRippleClickable(onClickLabel = spoken, role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    pick.select(look)
                                    onSelect(look)
                                }
                                .semantics { contentDescription = spoken },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier.size(minOf(44.dp, slot - 2.dp)).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                                    .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Icon(look.icon, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.bar)) }
                        }
                    }
                }
            }
        }
        val turned = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, Orientation.Horizontal, false)
        // No wider than the ring at its largest, or its empty corners would take a press meant for the look beside it.
        Box(Modifier.size(shutterSlot).scrollable(list, Orientation.Horizontal, enabled = shows, reverseDirection = turned, flingBehavior = snap, interactionSource = overShutter), contentAlignment = Alignment.Center) { shutter() }
    }
}

internal val CameraLook.label: Int
    get() = when (this) {
        CameraLook.None -> R.string.look_none
        CameraLook.Warm -> R.string.look_warm
        CameraLook.Mono -> R.string.look_mono
        CameraLook.Smooth -> R.string.look_smooth
        CameraLook.BlurBg -> R.string.look_blur
        CameraLook.Shades -> R.string.look_shades
    }

internal val CameraLook.spoken: Int
    get() = when (this) {
        CameraLook.None -> R.string.look_none_spoken
        CameraLook.Warm -> R.string.look_warm_spoken
        CameraLook.Mono -> R.string.look_mono_spoken
        CameraLook.Smooth -> R.string.look_smooth_spoken
        CameraLook.BlurBg -> R.string.look_blur_spoken
        CameraLook.Shades -> R.string.look_shades_spoken
    }

internal val CameraLook.icon: ImageVector
    get() = when (this) {
        CameraLook.None -> Ph.ProhibitBold
        CameraLook.Warm -> Ph.SunBold
        CameraLook.Mono -> Ph.CircleHalfBold
        CameraLook.Smooth -> Ph.SparkleBold
        CameraLook.BlurBg -> Ph.UserFocusBold
        CameraLook.Shades -> Ph.SunglassesBold
    }
