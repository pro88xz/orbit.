package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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

/** Round looks level with the shutter. The chosen one rests in the middle, where the shutter ring is drawn over it. */
@Composable
internal fun CameraLookRow(pick: CameraLookPick, selected: CameraLook, onSelect: (CameraLook) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val list = rememberLazyListState()
    val index = CameraLook.pack.indexOf(selected).coerceAtLeast(0)
    LaunchedEffect(index) { list.animateScrollToItem(index) }
    // A swipe picks whichever look comes to rest in the middle.
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var swiped by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) swiped = true }
    LaunchedEffect(list.isScrollInProgress, dragged) {
        if (!swiped || dragged || list.isScrollInProgress) return@LaunchedEffect
        swiped = false
        val info = list.layoutInfo
        val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
        val rest = info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) } ?: return@LaunchedEffect
        val look = CameraLook.pack[rest.index]
        pick.select(look)
        onSelect(look)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The middle slot is as wide as the shutter ring, so its neighbours stay clear of it.
        val middleSlot = OrbitShutter.ring + OrbitSpace.sm
        LazyRow(
            Modifier.fillMaxWidth().height(88.dp),
            state = list,
            flingBehavior = rememberSnapFlingBehavior(list),
            contentPadding = PaddingValues(horizontal = (maxWidth - middleSlot) / 2),
            horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
        itemsIndexed(CameraLook.pack, key = { _, look -> look.id }) { _, look ->
            val on = look == selected
            val label = stringResource(look.label)
            val spoken = stringResource(look.spoken)
            Column(
                Modifier.width(if (on) middleSlot else OrbitSpace.touch + OrbitSpace.xs)
                    .alpha(if (on) 0f else 1f)
                    .noRippleClickable(onClickLabel = spoken, role = Role.Button) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        pick.select(look)
                        onSelect(look)
                    }
                    .semantics { contentDescription = spoken },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(if (on) 56.dp else 48.dp).clip(CircleShape)
                        .background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                        .then(if (on) Modifier.border(3.dp, OrbitBone, CircleShape) else Modifier.border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), CircleShape)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(look.icon, spoken, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.bar))
                }
                Spacer(Modifier.height(OrbitSpace.xxs))
                Text(label, color = if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.soft), style = OrbitText.micro, maxLines = 1)
            }
        }
        }
    }
}

private val CameraLook.label: Int
    get() = when (this) {
        CameraLook.None -> R.string.look_none
        CameraLook.Warm -> R.string.look_warm
        CameraLook.Mono -> R.string.look_mono
        CameraLook.Smooth -> R.string.look_smooth
        CameraLook.BlurBg -> R.string.look_blur
        CameraLook.Shades -> R.string.look_shades
    }

private val CameraLook.spoken: Int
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
        CameraLook.Smooth -> Ph.UserBold
        CameraLook.BlurBg -> Ph.PersonSimpleBold
        CameraLook.Shades -> Ph.HeartBold
    }
