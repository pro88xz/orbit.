package com.devbangs.orbit

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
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

/** What is open over the camera while setting up. */
internal enum class StudioPanel { None, Settings, Plan, Mods, Comments, Audience, Rules, Cover, Date }

@Composable
internal fun LiveStudioScreen(
    onClose: () -> Unit,
    onLive: (LiveStream, LiveStudioDraft) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { LiveEngine(context.applicationContext) }
    val engineState by engine.state.collectAsState()
    // As they left it last time, so going live again is one more tap.
    var draft by remember { mutableStateOf(LiveSetup.read(context)) }
    LaunchedEffect(draft) { LiveSetup.save(context, draft) }
    var panel by remember { mutableStateOf(StudioPanel.None) }
    var covering by remember { mutableStateOf(false) }
    val rules = rememberLiveRules()
    LaunchedEffect(rules) { rules.load() }
    val dates = remember { LiveDates(context.applicationContext, scope) }
    LaunchedEffect(dates) { dates.load() }
    fun cover(place: String) {
        val old = draft.cover
        draft = draft.copy(cover = place)
        scope.launch { LiveCover.remove(context, old) }
    }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null) scope.launch {
            covering = true
            val place = LiveCover.upload(context, picked)
            covering = false
            if (place != null) cover(place) else Notice.show("Couldn't add that cover. Try again.")
        }
    }
    fun chooseCover() = pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = OrbitSpace.sm, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioRound(Ph.XBold, "Close", onClose)
            Spacer(Modifier.width(OrbitSpace.touch + OrbitSpace.xs))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                StudioMicPill(
                    level = engine.micLevel, muted = !draft.micOn || !granted,
                    modifier = Modifier.noRippleClickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = if (draft.micOn) "Mute" else "Unmute") {
                        val next = !draft.micOn
                        draft = draft.copy(micOn = next)
                        scope.launch { engine.setMic(next) }
                    }
                )
            }
            StudioRound(Ph.CameraRotateBold, "Flip camera") { draft = draft.copy(frontCamera = !draft.frontCamera) }
            Spacer(Modifier.width(OrbitSpace.xs))
            StudioRound(Ph.GearBold, "Live settings") { panel = StudioPanel.Settings }
        }
        if (granted) Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = 0.76f)).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveCoverTile(draft.cover, covering) { if (draft.cover.isBlank()) chooseCover() else panel = StudioPanel.Cover }
                    Spacer(Modifier.width(OrbitSpace.sm))
                    BasicTextField(
                        value = draft.title, onValueChange = { draft = draft.copy(title = it.take(80)) }, singleLine = true, cursorBrush = SolidColor(OrbitBone),
                        textStyle = TextStyle(color = OrbitBone, fontSize = 19.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f).heightIn(min = OrbitSpace.touch).wrapContentHeight(),
                        decorationBox = { inner ->
                            if (draft.title.isEmpty()) Text("Add a title", color = OrbitBone.copy(alpha = 0.6f), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            inner()
                        }
                    )
                }
                Spacer(Modifier.height(OrbitSpace.sm))
                LiveTypePicker(draft.topic, onSelect = { draft = draft.copy(topic = it) })
                Spacer(Modifier.height(OrbitSpace.sm))
                val who = LiveAudience.of(draft.visibility)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StudioControl(Ph.ChartBarBold, "Prepare", active = !draft.plan.empty) { panel = StudioPanel.Plan }
                    StudioControl(Ph.ShieldCheckBold, "Mods", active = rules.rules?.mods?.isNotEmpty() == true) { panel = StudioPanel.Mods }
                    StudioControl(Ph.ChatCircleBold, "Comments", active = draft.commentsOn, off = !draft.commentsOn) { panel = StudioPanel.Comments }
                    StudioControl(Ph.UsersThreeBold, "Guests", active = draft.allowGuests) { draft = draft.copy(allowGuests = !draft.allowGuests) }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    StudioControl(if (who == LiveAudience.Public) Ph.GlobeBold else Ph.UsersBold, who.label, active = who == LiveAudience.Public) { panel = StudioPanel.Audience }
                    StudioControl(if (draft.cameraOn) Ph.VideoCameraBold else Ph.VideoCameraSlashBold, "Camera", active = draft.cameraOn, off = !draft.cameraOn) {
                        draft = draft.copy(cameraOn = !draft.cameraOn, torch = if (draft.cameraOn) false else draft.torch)
                    }
                    StudioControl(Ph.LightningBold, "Light", active = draft.torch) {
                        if (engineState.torchReady) draft = draft.copy(torch = !draft.torch) else Notice.show("This camera has no light")
                    }
                    // Everything else is behind the gear at the top.
                    StudioControl(Ph.CalendarBold, "Schedule", active = dates.mine != null) { panel = StudioPanel.Date }
                }
                LiveReadyLine(LiveSetupLogic.ready(draft, rules.rules))
            }
            error?.let { Text(it, color = OrbitClay, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitSignal)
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
                Text(if (starting) "Starting" else "Go LIVE", color = OrbitVoid, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        val shut = { panel = StudioPanel.None }
        val settings = { panel = StudioPanel.Settings }
        when (panel) {
            StudioPanel.None -> Unit
            StudioPanel.Settings -> LiveSettingsSheet(draft, rules.rules, { draft = it }, { panel = it }, shut)
            StudioPanel.Plan -> LivePlanSheet(draft.plan, onSave = { draft = draft.copy(plan = it); shut() }, onBack = settings, onClose = shut)
            StudioPanel.Mods -> LiveSheet("Moderators", shut, settings) { ModsEditor(rules) }
            StudioPanel.Comments -> LiveSheet("Comment safety", shut, settings) {
                LiveCommentSafety(draft.commentsOn, { draft = draft.copy(commentsOn = it) }, draft.slowModeSeconds, { draft = draft.copy(slowModeSeconds = it) })
                WordsEditor(rules)
            }
            StudioPanel.Audience -> LiveAudienceSheet(draft.visibility, { draft = draft.copy(visibility = it); shut() }, settings, shut)
            StudioPanel.Date -> LivePlanner(dates, draft, onTitle = { draft = draft.copy(title = it) }, onClose = shut)
            StudioPanel.Rules -> LiveRulesTextSheet(draft.rules, { draft = draft.copy(rules = it); shut() }, settings, shut)
            StudioPanel.Cover -> LiveSheet("Cover", shut, settings) {
                Text("Pick a clear picture. It also shows when the camera is off.", color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
                LiveSheetRow(Ph.ImageBold, if (draft.cover.isBlank()) "Choose a picture" else "Choose another") { shut(); chooseCover() }
                if (draft.cover.isNotBlank()) LiveSheetRow(Ph.TrashBold, "Take it off", danger = true) { shut(); cover("") }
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
    val phase by rememberLoop(0f, 6.28f, 900, rest = 1f, label = "studioMic")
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
private fun StudioRound(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(OrbitSpace.touch).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.55f)).noRippleClickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = OrbitBone, modifier = Modifier.size(22.dp))
    }
}

/** On is a Bone disc. Something switched off that people will notice is Clay. */
@Composable
internal fun StudioControl(icon: ImageVector, label: String, active: Boolean = false, off: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp).noRippleClickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)) {
        Box(Modifier.size(OrbitSpace.touch).clip(CircleShape).background(if (active) OrbitBone else OrbitBone.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (off) OrbitClay else if (active) OrbitVoid else OrbitBone, modifier = Modifier.size(21.dp))
        }
        Text(label, color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
    }
}
