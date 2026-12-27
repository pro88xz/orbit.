package com.devbangs.orbit

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
internal fun LiveStudioScreen(
    onClose: () -> Unit,
    onLive: (LiveStream, LiveStudioDraft) -> Unit,
    onWatchLive: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { LiveEngine(context.applicationContext) }
    val engineState by engine.state.collectAsState()
    var draft by remember { mutableStateOf(LiveStudioDraft()) }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    var countdown by remember { mutableIntStateOf(0) }
    var starting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val handle = remember { deviceHandle(context) }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        if (!granted) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }
    // The first time, the meter can only start once the microphone has been allowed.
    LaunchedEffect(granted) { if (granted) engine.startMicMeter() }
    LaunchedEffect(Unit) {
        while (!granted) {
            delay(1000)
            granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            engine.stopMicMeter()
            engine.disconnect()
        }
    }
    LaunchedEffect(draft.torch, draft.frontCamera, draft.cameraOn, draft.micOn) {
        engine.applyHostMedia(draft.cameraOn, draft.micOn, draft.frontCamera, draft.torch && draft.cameraOn)
        engine.setTorch(draft.torch && draft.cameraOn)
    }

    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        if (granted && draft.cameraOn) {
            LiveCameraPreview(engine, draft.frontCamera, enabled = true, modifier = Modifier.fillMaxSize())
        } else {
            if (granted) Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.Center) {
                LiveAudioWaveform(engine.micLevel, active = draft.micOn, modifier = Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 40.dp))
            }
        }
        LiveFrontFillLight(enabled = granted && draft.cameraOn && draft.frontCamera && draft.torch)
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(140.dp)
                .background(Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = 0.72f), Color.Transparent)))
        )
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.42f))
                    .noRippleClickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.XBold, "Close", tint = OrbitBone, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            StudioMicPill(
                level = engine.micLevel,
                muted = !draft.micOn || !granted,
                modifier = Modifier.noRippleClickable {
                    val next = !draft.micOn
                    draft = draft.copy(micOn = next)
                    scope.launch { engine.setMic(next) }
                }
            )
            Spacer(Modifier.weight(1f))
            Text(
                "Watch live",
                color = OrbitBone,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
                    .background(OrbitVoid.copy(alpha = 0.42f))
                    .border(1.dp, OrbitBone.copy(alpha = 0.16f), RoundedCornerShape(OrbitRadius.pill))
                    .noRippleClickable(onClick = onWatchLive)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        if (granted) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, OrbitVoid.copy(alpha = 0.55f), OrbitVoid.copy(alpha = 0.92f))
                    )
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(OrbitVoid.copy(alpha = 0.62f))
                    .border(1.dp, OrbitBone.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(OrbitVoid), contentAlignment = Alignment.Center) {
                        Text(handle.firstOrNull()?.uppercase() ?: "?", color = OrbitBone, fontWeight = FontWeight.Bold)
                        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Spacer(Modifier.width(12.dp))
                    BasicTextField(
                        value = draft.title,
                        onValueChange = { draft = draft.copy(title = it.take(80)) },
                        singleLine = true,
                        cursorBrush = SolidColor(OrbitSignal),
                        textStyle = TextStyle(color = OrbitBone, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (draft.title.isEmpty()) Text("Add a title...", color = OrbitBone.copy(alpha = 0.4f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            inner()
                        }
                    )
                }
                Spacer(Modifier.height(OrbitSpace.md))
                LiveTypePicker(draft.topic, onSelect = { draft = draft.copy(topic = it) })
                Text(LiveToolLogic.pitch(draft.topic), color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                Spacer(Modifier.height(OrbitSpace.md))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StudioControl(Ph.CameraRotateBold, "Flip") { draft = draft.copy(frontCamera = !draft.frontCamera) }
                    StudioControl(
                        Ph.LightningBold,
                        "Light",
                        active = draft.torch
                    ) {
                        if (engineState.torchReady) draft = draft.copy(torch = !draft.torch) else Notice.show("This camera has no light")
                    }
                    StudioControl(
                        if (draft.micOn) Ph.MicrophoneBold else Ph.MicrophoneSlashBold,
                        if (draft.micOn) "Mic" else "Muted",
                        active = draft.micOn
                    ) {
                        val next = !draft.micOn
                        draft = draft.copy(micOn = next)
                        scope.launch { engine.setMic(next) }
                    }
                    StudioControl(
                        if (draft.cameraOn) Ph.VideoCameraBold else Ph.VideoCameraSlashBold,
                        "Camera",
                        active = draft.cameraOn
                    ) { draft = draft.copy(cameraOn = !draft.cameraOn, torch = if (draft.cameraOn) false else draft.torch) }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StudioControl(Ph.UsersThreeBold, "Guests", active = draft.allowGuests) {
                        draft = draft.copy(allowGuests = !draft.allowGuests)
                    }
                    StudioControl(
                        Ph.HourglassBold,
                        if (draft.slowModeSeconds == 0) "Slow mode" else "${draft.slowModeSeconds}s",
                        active = draft.slowModeSeconds > 0
                    ) {
                        val i = LIVE_SLOW_MODES.indexOf(draft.slowModeSeconds).let { if (it < 0) 0 else it }
                        draft = draft.copy(slowModeSeconds = LIVE_SLOW_MODES[(i + 1) % LIVE_SLOW_MODES.size])
                    }
                    StudioControl(
                        if (draft.visibility == "public") Ph.GlobeBold else Ph.UsersBold,
                        if (draft.visibility == "public") "Public" else "Followers",
                        active = draft.visibility == "public"
                    ) {
                        draft = draft.copy(visibility = if (draft.visibility == "public") "followers" else "public")
                    }
                    // Keeps the three lined up under the row above.
                    Spacer(Modifier.width(72.dp))
                }
            }
            error?.let { Text(it, color = OrbitClay, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(OrbitSignal)
                    .noRippleClickable(enabled = !starting && granted) {
                        starting = true
                        error = null
                        scope.launch {
                            try {
                                for (n in 3 downTo 1) {
                                    countdown = n
                                    delay(700)
                                }
                                countdown = 0
                                val stream = LiveRepository.createStream(context, draft)
                                starting = false
                                if (stream == null) error = "Couldn't start live. Sign in and try again."
                                else onLive(stream, draft)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                countdown = 0
                                starting = false
                                error = "Couldn't start live. Sign in and try again."
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (starting) "Starting" else "Go LIVE", color = OrbitVoid, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
            }
        }
        if (countdown > 0) {
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.42f)), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(148.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.55f))
                        .border(2.dp, OrbitSignal.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("$countdown", color = OrbitSignal, fontSize = 84.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (!granted) {
            PermissionState(
                "Camera and microphone", "Orbit needs both to go live.", "Allow",
                onAction = { ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                // Android stops asking after two refusals, and then only its own settings can turn them on.
                secondary = "Open settings",
                onSecondary = {
                    context.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", context.packageName, null)
                        )
                    )
                },
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun StudioMicPill(level: kotlinx.coroutines.flow.StateFlow<Float>, muted: Boolean, modifier: Modifier = Modifier) {
    val loud by level.collectAsState()
    val phase by rememberInfiniteTransition(label = "studioMic").animateFloat(
        0f, 6.28f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "studioMicPhase"
    )
    Row(
        modifier
            .clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = 0.5f))
            .border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(OrbitRadius.pill))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(width = 22.dp, height = 14.dp)) {
            val bars = 4
            val gap = size.width / bars
            val energy = if (muted) 0.12f else (0.22f + loud * 0.78f)
            for (i in 0 until bars) {
                val wave = (sin((phase + i * 0.9f).toDouble()).toFloat() * 0.5f + 0.5f)
                val h = size.height * (0.22f + 0.78f * wave * energy)
                val x = gap * i + gap / 2f
                drawLine(
                    color = if (muted) OrbitBone.copy(alpha = 0.4f) else OrbitSignal,
                    start = Offset(x, size.height / 2f - h / 2f),
                    end = Offset(x, size.height / 2f + h / 2f),
                    strokeWidth = 3.2f,
                    cap = StrokeCap.Round
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (muted) "Muted" else "Mic ready",
            color = OrbitBone,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun StudioControl(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp).noRippleClickable(onClick = onClick)) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (active) OrbitBone else OrbitBone.copy(alpha = 0.08f))
                .border(1.dp, OrbitBone.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = if (active) OrbitVoid else OrbitBone, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = OrbitBone.copy(alpha = 0.86f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
