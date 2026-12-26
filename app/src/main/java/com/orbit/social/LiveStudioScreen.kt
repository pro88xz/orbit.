package com.orbit.social

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        if (!granted) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        engine.startMicMeter()
    }
    DisposableEffect(Unit) {
        onDispose {
            engine.stopMicMeter()
            engine.disconnect()
        }
    }

    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        if (granted && draft.cameraOn) {
            LiveCameraPreview(engine, draft.frontCamera, draft.torch, enabled = countdown == 0, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.Center) {
                LiveAudioWaveform(engineState.micLevel, active = granted, modifier = Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 40.dp))
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(160.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = 0.7f), androidx.compose.ui.graphics.Color.Transparent)))
        )
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Close, "Close", tint = OrbitBone, modifier = Modifier.size(26.dp).noRippleClickable(onClick = onClose))
            Spacer(Modifier.weight(1f))
            Text("Go Live", color = OrbitBone, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                "Watch live",
                color = OrbitBone,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.noRippleClickable(onClick = onWatchLive)
            )
        }
        Column(
            Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 64.dp, end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StudioRound(Icons.Outlined.Cameraswitch, "Flip") { draft = draft.copy(frontCamera = !draft.frontCamera, torch = false) }
            StudioRound(Icons.Outlined.FlashOn, "Torch", active = draft.torch) {
                if (!draft.frontCamera) draft = draft.copy(torch = !draft.torch)
            }
        }
        val ring by animateFloatAsState(0.35f + engineState.micLevel * 0.65f, label = "micRing")
        Box(
            Modifier.align(Alignment.Center).size(92.dp).graphicsLayer { alpha = 0.9f }
                .border((2 + 6 * ring).dp, OrbitSignal.copy(alpha = 0.35f + 0.5f * engineState.micLevel), CircleShape)
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, OrbitVoid.copy(alpha = 0.92f))))
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            BasicTextField(
                value = draft.title,
                onValueChange = { draft = draft.copy(title = it.take(80)) },
                singleLine = true,
                cursorBrush = SolidColor(OrbitSignal),
                textStyle = TextStyle(color = OrbitBone, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (draft.title.isEmpty()) Text("Name this live", color = OrbitBone.copy(alpha = 0.4f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    inner()
                }
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LIVE_TOPICS.forEach { topic ->
                    val on = draft.topic == topic
                    Text(
                        topic,
                        color = if (on) OrbitVoid else OrbitBone,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
                            .background(if (on) OrbitSignal else OrbitBone.copy(alpha = 0.12f))
                            .noRippleClickable { draft = draft.copy(topic = topic) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (draft.visibility == "public") "Public" else "Followers", color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone.copy(alpha = 0.12f))
                        .noRippleClickable { draft = draft.copy(visibility = if (draft.visibility == "public") "followers" else "public") }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text("Co-hosts", color = OrbitBone.copy(alpha = 0.8f), fontSize = 13.sp)
                Switch(
                    checked = draft.allowGuests,
                    onCheckedChange = { draft = draft.copy(allowGuests = it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = OrbitVoid, checkedTrackColor = OrbitSignal, uncheckedTrackColor = OrbitBone.copy(alpha = 0.2f))
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Slow mode", color = OrbitBone.copy(alpha = 0.7f), fontSize = 13.sp)
                LIVE_SLOW_MODES.forEach { sec ->
                    val on = draft.slowModeSeconds == sec
                    Text(
                        if (sec == 0) "Off" else "${sec}s",
                        color = if (on) OrbitVoid else OrbitBone,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
                            .background(if (on) OrbitSignal else OrbitBone.copy(alpha = 0.12f))
                            .noRippleClickable { draft = draft.copy(slowModeSeconds = sec) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            error?.let { Text(it, color = OrbitClay, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(OrbitSignal)
                    .noRippleClickable(enabled = !starting && granted) {
                        starting = true
                        error = null
                        scope.launch {
                            for (n in 3 downTo 1) {
                                countdown = n
                                delay(700)
                            }
                            countdown = 0
                            val stream = LiveRepository.createStream(context, draft)
                            starting = false
                            if (stream == null) error = "Couldn't start live. Sign in and try again."
                            else onLive(stream, draft)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(if (starting) "Starting" else "Go Live", color = OrbitVoid, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (countdown > 0) {
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                Text("$countdown", color = OrbitSignal, fontSize = 96.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (!granted) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Camera and microphone are needed to go live.", color = OrbitBone, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                Text("Allow", color = OrbitVoid, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitSignal).noRippleClickable {
                    ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }.padding(horizontal = 18.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun StudioRound(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.5f)).noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, tint = if (active) OrbitSignal else OrbitBone, modifier = Modifier.size(22.dp))
    }
}
