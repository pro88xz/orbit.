package com.devbangs.orbit

import android.view.InputDevice
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/** What a fold in the window means for the screen. A fold lying flat changes nothing. */
internal fun postureOf(halfOpen: Boolean, separating: Boolean, horizontal: Boolean): Posture = when {
    horizontal && halfOpen -> Posture.Tabletop
    !horizontal && (halfOpen || separating) -> Posture.Book
    else -> Posture.Flat
}

/** Orbit's own window, which on a split screen or a desktop is not the size of the display, and where it folds. */
@Composable
internal fun rememberOrbitWindow(): OrbitWindow {
    val density = LocalDensity.current
    val activity = LocalContext.current as? ComponentActivity
    val pixels = LocalWindowInfo.current.containerSize
    val fold by produceState<FoldingFeature?>(null, activity) {
        if (activity == null) return@produceState
        // Some phones ship without the part of Android that answers this. They have no fold to ask about.
        runCatching { WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info -> value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() } }
    }
    // Looked at again whenever the window changes, which plugging something into a tablet nearly always does.
    val keys = LocalConfiguration.current.keyboard + LocalConfiguration.current.navigation * 10
    val mouse = remember(pixels, keys) { InputDevice.getDeviceIds().any { id -> InputDevice.getDevice(id)?.let { !it.isVirtual && (it.supportsSource(InputDevice.SOURCE_MOUSE) || it.supportsSource(InputDevice.SOURCE_TOUCHPAD)) } == true } }
    return remember(pixels, density, fold, mouse) {
        with(density) {
            val f = fold
            val across = f?.orientation == FoldingFeature.Orientation.HORIZONTAL
            val posture = if (f == null) Posture.Flat else postureOf(f.state == FoldingFeature.State.HALF_OPENED, f.isSeparating, across)
            OrbitWindow(
                DpSize(pixels.width.toDp(), pixels.height.toDp()), posture,
                if (f == null || posture == Posture.Flat) 0.dp else if (across) f.bounds.centerY().toDp() else f.bounds.centerX().toDp(),
                mouse
            )
        }
    }
}

/**
 * A list and what it opens, side by side. A fold decides where they part. On a flat screen the line between them can be
 * dragged, and stays where it was left.
 */
@Composable
internal fun TwoPanes(list: @Composable (Modifier) -> Unit, detail: @Composable (Modifier) -> Unit) {
    val window = orbitWindow
    val density = LocalDensity.current
    val c = OrbitTheme.colors
    var wanted by rememberSaveable { mutableFloatStateOf(360f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxWidth
        val left = window.listPane(room, wanted.dp)
        Row(Modifier.fillMaxSize()) {
            list(Modifier.width(left).fillMaxHeight())
            Box(
                Modifier.width(OrbitSpace.xs).fillMaxHeight()
                    .then(
                        if (window.posture == Posture.Book) Modifier
                        else Modifier.pointerHoverIcon(PointerIcon.Hand).draggable(
                            rememberDraggableState { wanted = (window.listPane(room, wanted.dp).value + with(density) { it.toDp().value }).coerceIn(280f, 640f) }, Orientation.Horizontal
                        )
                    ),
                contentAlignment = Alignment.Center
            ) { Box(Modifier.width(1.dp).fillMaxHeight().background(c.line)) }
            detail(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** Enter sends from a real keyboard, as it does on a computer. Shift and Enter starts a new line. */
internal fun Modifier.sendsOnEnter(send: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
    if (!enter || e.isShiftPressed) false else { if (e.type == KeyEventType.KeyDown) send(); true }
}
