package com.orbit.social

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.participant.ConnectionQuality
import io.livekit.android.room.participant.VideoTrackPublishDefaults
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.LocalVideoTrackOptions
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoCaptureParameter
import io.livekit.android.room.track.VideoEncoding
import io.livekit.android.room.track.VideoPreset169
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

internal data class LiveEngineState(
    val link: LiveLinkState = LiveLinkState.Idle,
    val quality: LiveQuality = LiveQuality.Unknown,
    val localPreview: Boolean = true,
    val cameraOn: Boolean = true,
    val micOn: Boolean = true,
    val frontCamera: Boolean = true,
    val torch: Boolean = false,
    val micLevel: Float = 0f,
    val speakingIds: Set<String> = emptySet(),
    val remoteVideo: Map<String, VideoTrack> = emptyMap(),
    val localVideo: VideoTrack? = null,
    val participantCount: Int = 1,
    val error: String? = null
)

/**
 * LiveKit session plus a CameraX preview that never touches the Create recording pipeline.
 * When live-token is not configured the CameraX preview stays up so Studio and Room remain usable.
 */
internal class LiveEngine(private val appContext: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(LiveEngineState())
    val state: StateFlow<LiveEngineState> = _state

    var room: Room? = null
        private set
    private var eventsJob: Job? = null
    private var meterJob: Job? = null
    private var camera: Camera? = null
    private var previewOwner: LifecycleOwner? = null

    fun hasAvPermissions(): Boolean {
        val cam = ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return cam && mic
    }

    fun bindPreviewCamera(camera: Camera?) {
        this.camera = camera
        applyTorch()
    }

    fun startMicMeter() {
        if (meterJob?.isActive == true) return
        meterJob = scope.launch(Dispatchers.IO) {
            val granted = ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!granted) return@launch
            val min = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return@launch
            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    16_000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    min * 2
                )
            }.getOrNull() ?: return@launch
            val buf = ShortArray(min)
            try {
                recorder.startRecording()
                while (isActive) {
                    val n = recorder.read(buf, 0, buf.size)
                    if (n > 0) {
                        var peak = 0
                        for (i in 0 until n) peak = max(peak, abs(buf[i].toInt()))
                        val level = (peak / 32768f).coerceIn(0f, 1f)
                        _state.value = _state.value.copy(micLevel = level)
                    }
                    delay(50)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
    }

    fun stopMicMeter() {
        meterJob?.cancel()
        meterJob = null
        _state.value = _state.value.copy(micLevel = 0f)
    }

    suspend fun connect(token: LiveToken, publish: Boolean) {
        if (!token.configured || token.url.isNullOrBlank() || token.token.isNullOrBlank()) {
            _state.value = _state.value.copy(
                link = LiveLinkState.LocalPreview,
                localPreview = true,
                error = null
            )
            startMicMeter()
            return
        }
        disconnectRoomOnly()
        stopMicMeter()
        _state.value = _state.value.copy(link = LiveLinkState.Connecting, localPreview = false, error = null)
        try {
            val created = LiveKit.create(appContext)
            room = created
            listen(created)
            withContext(Dispatchers.IO) {
                created.connect(token.url, token.token)
            }
            if (publish) {
                created.localParticipant.setMicrophoneEnabled(_state.value.micOn)
                if (_state.value.cameraOn) enableCamera(created, _state.value.frontCamera)
            }
            refreshTracks(created)
            _state.value = _state.value.copy(
                link = LiveLinkState.Connected,
                localPreview = false,
                participantCount = 1 + created.remoteParticipants.size
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                link = LiveLinkState.LocalPreview,
                localPreview = true,
                error = e.message ?: "Couldn't reach LiveKit"
            )
            startMicMeter()
        }
    }

    suspend fun setMic(on: Boolean) {
        _state.value = _state.value.copy(micOn = on)
        room?.localParticipant?.setMicrophoneEnabled(on)
    }

    suspend fun setCamera(on: Boolean) {
        _state.value = _state.value.copy(cameraOn = on)
        val r = room ?: return
        if (on) enableCamera(r, _state.value.frontCamera) else r.localParticipant.setCameraEnabled(false)
        refreshTracks(r)
    }

    suspend fun flipCamera() {
        val next = !_state.value.frontCamera
        _state.value = _state.value.copy(frontCamera = next, torch = if (next) false else _state.value.torch)
        val track = room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack
        if (track != null) {
            track.switchCamera(position = if (next) CameraPosition.FRONT else CameraPosition.BACK)
        }
        applyTorch()
        room?.let { refreshTracks(it) }
    }

    fun setTorch(on: Boolean) {
        _state.value = _state.value.copy(torch = on && !_state.value.frontCamera)
        applyTorch()
        val track = room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack
        runCatching {
            track?.javaClass?.methods?.firstOrNull { it.name == "enableTorch" && it.parameterTypes.size == 1 }
                ?.invoke(track, _state.value.torch)
        }
    }

    suspend fun publishReaction() {
        val payload = JSONObject().put("t", "spark").put("n", 1).toString().toByteArray()
        runCatching { room?.localParticipant?.publishData(payload) }
    }

    fun disconnect() {
        stopMicMeter()
        disconnectRoomOnly()
        camera = null
        _state.value = LiveEngineState()
    }

    private fun disconnectRoomOnly() {
        eventsJob?.cancel()
        eventsJob = null
        runCatching { room?.disconnect() }
        runCatching { room?.release() }
        room = null
    }

    private suspend fun enableCamera(room: Room, front: Boolean) {
        val options = LocalVideoTrackOptions(
            position = if (front) CameraPosition.FRONT else CameraPosition.BACK,
            captureParams = VideoCaptureParameter(1920, 1080, 30)
        )
        room.localParticipant.videoTrackCaptureDefaults = options
        room.localParticipant.videoTrackPublishDefaults = VideoTrackPublishDefaults(
            videoEncoding = VideoEncoding(maxBitrate = 3_000_000, maxFps = 30),
            simulcast = true,
            videoCodec = "VP8",
            simulcastLayers = listOf(VideoPreset169.H720, VideoPreset169.H360)
        )
        room.localParticipant.setCameraEnabled(true)
        val track = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack
        if (track != null && track.options.position != options.position) {
            track.switchCamera(position = options.position)
        }
        // Ask the capturer for 1080p when the runtime exposes VideoPreset169.H1080.
        runCatching {
            val preset = VideoPreset169.H1080
            track?.restartTrack(LocalVideoTrackOptions(position = options.position, captureParams = preset.capture))
        }
    }

    private fun applyTorch() {
        val cam = camera ?: return
        val enable = _state.value.torch && cam.cameraInfo.hasFlashUnit()
        runCatching { cam.cameraControl.enableTorch(enable) }
    }

    private fun listen(room: Room) {
        eventsJob?.cancel()
        eventsJob = scope.launch {
            room.events.collect { event ->
                when (event) {
                    is RoomEvent.Reconnecting -> _state.value = _state.value.copy(link = LiveLinkState.Reconnecting)
                    is RoomEvent.Reconnected -> {
                        _state.value = _state.value.copy(link = LiveLinkState.Connected)
                        refreshTracks(room)
                    }
                    is RoomEvent.Disconnected -> _state.value = _state.value.copy(link = LiveLinkState.Failed)
                    is RoomEvent.TrackSubscribed, is RoomEvent.TrackUnsubscribed,
                    is RoomEvent.TrackMuted, is RoomEvent.TrackUnmuted,
                    is RoomEvent.ParticipantConnected, is RoomEvent.ParticipantDisconnected,
                    is RoomEvent.LocalTrackSubscribed -> refreshTracks(room)
                    is RoomEvent.ConnectionQualityChanged -> {
                        if (event.participant == room.localParticipant) {
                            _state.value = _state.value.copy(quality = mapQuality(event.quality))
                        }
                    }
                    is RoomEvent.ActiveSpeakersChanged -> {
                        _state.value = _state.value.copy(
                            speakingIds = event.speakers.mapNotNull { it.identity?.value ?: it.sid.value }.toSet()
                        )
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun refreshTracks(room: Room) {
        val local = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
        val remotes = mutableMapOf<String, VideoTrack>()
        room.remoteParticipants.values.forEach { p ->
            val track = p.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
            val key = p.identity?.value ?: p.sid.value
            if (track != null) remotes[key] = track
        }
        _state.value = _state.value.copy(
            localVideo = local,
            remoteVideo = remotes,
            participantCount = 1 + room.remoteParticipants.size,
            cameraOn = local != null && room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.muted != true,
            micOn = room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.muted != true
        )
    }

    private fun mapQuality(q: ConnectionQuality) = when (q) {
        ConnectionQuality.EXCELLENT -> LiveQuality.Excellent
        ConnectionQuality.GOOD -> LiveQuality.Good
        ConnectionQuality.POOR -> LiveQuality.Poor
        ConnectionQuality.LOST -> LiveQuality.Lost
        else -> LiveQuality.Unknown
    }
}

@Composable
internal fun LiveCameraPreview(
    engine: LiveEngine,
    front: Boolean,
    torch: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(enabled, front, lifecycleOwner) {
        if (!enabled) {
            engine.bindPreviewCamera(null)
            return@DisposableEffect onDispose { }
        }
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        val listener = Runnable {
            provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            runCatching {
                provider?.unbindAll()
                val cam = provider?.bindToLifecycle(lifecycleOwner, selector, preview)
                engine.bindPreviewCamera(cam)
                engine.setTorch(torch)
            }
        }
        future.addListener(listener, executor)
        onDispose {
            engine.bindPreviewCamera(null)
            runCatching { provider?.unbindAll() }
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier.fillMaxSize())
}

@Composable
internal fun LiveKitVideo(
    engine: LiveEngine,
    track: VideoTrack?,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    val room = engine.room
    if (room == null || track == null) {
        Box(modifier.background(OrbitVoid))
        return
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            TextureViewRenderer(context).apply {
                room.initVideoRenderer(this)
                setMirror(mirror)
                track.addRenderer(this)
            }
        },
        update = { view ->
            view.setMirror(mirror)
        },
        onRelease = { view ->
            track.removeRenderer(view)
            view.release()
        }
    )
}

@Composable
internal fun LiveAudioWaveform(
    level: Float,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        while (active) {
            phase += 0.18f
            delay(16)
        }
    }
    val energy = if (active) (0.18f + level * 0.82f) else 0.12f
    Canvas(modifier) {
        val mid = size.height / 2f
        val bars = 28
        val gap = size.width / bars
        for (i in 0 until bars) {
            val wave = (sin((phase + i * 0.45f).toDouble()).toFloat() * 0.5f + 0.5f)
            val h = size.height * 0.12f + size.height * 0.62f * wave * energy
            val x = gap * i + gap / 2f
            drawLine(
                color = OrbitSignal,
                start = Offset(x, mid - h / 2f),
                end = Offset(x, mid + h / 2f),
                strokeWidth = 4.5f,
                cap = StrokeCap.Round
            )
        }
    }
}
