package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs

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
    val shutterSlot = OrbitShutter.ring * 1.2f + OrbitShutter.halo.dp * 2
    LaunchedEffect(index) { list.animateScrollToItem(index) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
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
    BoxWithConstraints(Modifier.fillMaxWidth().height(shutterSlot), contentAlignment = Alignment.Center) {
        if (shows) LazyRow(
            Modifier.fillMaxWidth().height(shutterSlot),
            state = list,
            flingBehavior = rememberSnapFlingBehavior(list),
            contentPadding = PaddingValues(horizontal = ((maxWidth - shutterSlot) / 2).coerceAtLeast(0.dp)),
            horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(CameraLook.pack, key = { _, look -> look.id }) { _, look ->
                val on = look == selected
                val spoken = stringResource(look.spoken)
                Box(
                    Modifier.width(if (on) shutterSlot else OrbitSpace.touch + OrbitSpace.xs).height(shutterSlot),
                    contentAlignment = Alignment.Center
                ) {
                    if (!on) {
                        Box(
                            Modifier.size(52.dp).clip(CircleShape)
                                .background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                                .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), CircleShape)
                                .noRippleClickable(onClickLabel = spoken, role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    pick.select(look)
                                    onSelect(look)
                                }
                                .semantics { contentDescription = spoken },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(look.icon, spoken, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.bar))
                        }
                    }
                }
            }
        }
        shutter()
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
