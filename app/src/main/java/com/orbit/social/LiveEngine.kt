package com.orbit.social

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.view.ViewGroup
import android.view.WindowManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

internal data class LiveEngineState(
    val link: LiveLinkState = LiveLinkState.Idle,
    val quality: LiveQuality = LiveQuality.Unknown,
    val localPreview: Boolean = true,
    val previewActive: Boolean = true,
    val cameraOn: Boolean = true,
    val micOn: Boolean = true,
    val frontCamera: Boolean = true,
    val torch: Boolean = false,
    val micLevel: Float = 0f,
    val speakingIds: Set<String> = emptySet(),
    val remoteVideo: Map<String, VideoTrack> = emptyMap(),
    val localVideo: VideoTrack? = null,
    val participantCount: Int = 1,
    val keysConfigured: Boolean = false,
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

    fun applyHostMedia(cameraOn: Boolean, micOn: Boolean, frontCamera: Boolean, torch: Boolean) {
        _state.value = _state.value.copy(
            cameraOn = cameraOn,
            micOn = micOn,
            frontCamera = frontCamera,
            torch = torch,
            localPreview = true,
            previewActive = cameraOn
        )
    }

    fun bindPreviewCamera(camera: Camera?, front: Boolean) {
        this.camera = camera
        _state.value = _state.value.copy(frontCamera = front)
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
                    MediaRecorder.AudioSource.MIC,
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun stopMicMeter() {
        meterJob?.cancel()
        meterJob = null
        _state.value = _state.value.copy(micLevel = 0f)
    }

    suspend fun connect(token: LiveToken, publish: Boolean) {
        if (LiveLogic.keysMissing(token)) {
            _state.value = _state.value.copy(
                link = LiveLinkState.LocalPreview,
                localPreview = true,
                previewActive = _state.value.cameraOn,
                keysConfigured = false,
                error = null
            )
            startMicMeter()
            return
        }
        disconnectRoomOnly()
        stopMicMeter()
        // Keep CameraX preview up until LiveKit is connected and a local video track exists.
        // localPreview stays false while Connecting so the keys-missing banner cannot flash.
        _state.value = _state.value.copy(
            link = LiveLinkState.Connecting,
            localPreview = LiveLogic.localPreviewWhileConnecting(),
            previewActive = _state.value.cameraOn,
            keysConfigured = true,
            error = null
        )
        try {
            val created = LiveKit.create(
                appContext,
                overrides = LiveKitOverrides(
                    audioOptions = AudioOptions(audioOutputType = AudioType.MediaAudioType())
                )
            )
            room = created
            listen(created)
            // LiveKit Android 2.23.1 Room.connect is a suspend function that owns its dispatcher.
            created.connect(LiveLogic.normalizeLiveKitUrl(token.url), token.token!!)
            var cameraError: String? = null
            if (publish) {
                runLive { created.localParticipant.setMicrophoneEnabled(_state.value.micOn) }
                if (_state.value.cameraOn) {
                    // Release CameraX before LiveKit opens Camera2 so the camera is claimed once.
                    _state.value = _state.value.copy(previewActive = false)
                    delay(450)
                    cameraError = enableCamera(created, _state.value.frontCamera)
                }
            }
            refreshTracks(created)
            val localVideo = _state.value.localVideo
            val keepPreview = publish && _state.value.cameraOn && localVideo == null
            if (keepPreview && cameraError.isNullOrBlank()) {
                cameraError = "Camera track did not publish"
            }
            _state.value = _state.value.copy(
                link = LiveLinkState.Connected,
                localPreview = keepPreview,
                previewActive = keepPreview,
                participantCount = 1 + created.remoteParticipants.size,
                keysConfigured = true,
                error = if (keepPreview) cameraError else null
            )
            if (keepPreview) startMicMeter()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            disconnectRoomOnly()
            _state.value = _state.value.copy(
                link = LiveLinkState.LocalPreview,
                localPreview = true,
                previewActive = _state.value.cameraOn,
                keysConfigured = true,
                error = t.message ?: "Couldn't reach LiveKit"
            )
            startMicMeter()
        }
    }

    suspend fun setMic(on: Boolean) {
        _state.value = _state.value.copy(micOn = on)
        runLive { room?.localParticipant?.setMicrophoneEnabled(on) }
    }

    suspend fun setCamera(on: Boolean) {
        _state.value = _state.value.copy(
            cameraOn = on,
            previewActive = on && (_state.value.localPreview || _state.value.localVideo == null),
            localPreview = if (!on) false else _state.value.localPreview
        )
        val r = room ?: return
        try {
            var cameraError: String? = null
            if (on) {
                _state.value = _state.value.copy(previewActive = false)
                delay(450)
                cameraError = enableCamera(r, _state.value.frontCamera)
            } else {
                runLive { r.localParticipant.setCameraEnabled(false) }
            }
            refreshTracks(r)
            if (on && _state.value.localVideo == null) {
                _state.value = _state.value.copy(
                    localPreview = true,
                    previewActive = true,
                    error = cameraError ?: "Camera track did not publish"
                )
            } else if (on) {
                _state.value = _state.value.copy(localPreview = false, previewActive = false, error = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                localPreview = on,
                previewActive = on,
                cameraOn = on,
                error = t.message ?: "Couldn't start the camera"
            )
        }
    }

    suspend fun flipCamera() {
        val next = !_state.value.frontCamera
        _state.value = _state.value.copy(frontCamera = next)
        try {
            val track = room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack
            if (track != null) {
                track.switchCamera(position = if (next) CameraPosition.FRONT else CameraPosition.BACK)
            }
            applyTorch()
            room?.let { refreshTracks(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    fun setTorch(on: Boolean) {
        _state.value = _state.value.copy(torch = on)
        try {
            applyTorch()
            val track = room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack
            val hardware = on && !_state.value.frontCamera
            track?.javaClass?.methods?.firstOrNull { it.name == "enableTorch" && it.parameterTypes.size == 1 }
                ?.invoke(track, hardware)
        } catch (_: Throwable) {
        }
    }

    suspend fun publishReaction() {
        val payload = JSONObject().put("t", "spark").put("n", 1).toString().toByteArray()
        runCatching { room?.localParticipant?.publishData(payload) }
    }

    fun disconnect() {
        try {
            stopMicMeter()
            disconnectRoomOnly()
            camera = null
            _state.value = LiveEngineState()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            room = null
            camera = null
            _state.value = LiveEngineState()
        }
    }

    private fun disconnectRoomOnly() {
        eventsJob?.cancel()
        eventsJob = null
        runCatching { room?.disconnect() }
        runCatching { room?.release() }
        room = null
    }

    private suspend fun enableCamera(room: Room, front: Boolean): String? {
        val first = publishCamera(room, front, fullHd = true)
        if (first == null && localCameraTrack(room) != null) return null
        runLive { room.localParticipant.setCameraEnabled(false) }
        delay(400)
        val second = publishCamera(room, front, fullHd = false)
        if (second == null && localCameraTrack(room) != null) return null
        return second ?: first ?: "Camera failed to publish"
    }

    private suspend fun publishCamera(room: Room, front: Boolean, fullHd: Boolean): String? {
        return try {
            val capture = if (fullHd) {
                runCatching { VideoPreset169.H1080.capture }.getOrElse {
                    VideoCaptureParameter(1920, 1080, 30)
                }
            } else {
                runCatching { VideoPreset169.H720.capture }.getOrElse {
                    VideoCaptureParameter(1280, 720, 30)
                }
            }
            val options = LocalVideoTrackOptions(
                position = if (front) CameraPosition.FRONT else CameraPosition.BACK,
                captureParams = capture
            )
            room.localParticipant.videoTrackCaptureDefaults = options
            room.localParticipant.videoTrackPublishDefaults = if (fullHd) {
                VideoTrackPublishDefaults(
                    videoEncoding = VideoEncoding(maxBitrate = 3_000_000, maxFps = 30),
                    simulcast = true,
                    videoCodec = "VP8",
                    simulcastLayers = listOf(VideoPreset169.H720, VideoPreset169.H360)
                )
            } else {
                VideoTrackPublishDefaults(
                    videoEncoding = VideoEncoding(maxBitrate = 1_800_000, maxFps = 30),
                    simulcast = false,
                    videoCodec = "VP8"
                )
            }
            val published = room.localParticipant.setCameraEnabled(true)
            val track = localCameraTrack(room)
            if (track != null && track.options.position != options.position) {
                runCatching { track.switchCamera(position = options.position) }
            }
            when {
                !published -> if (fullHd) "1080p camera publish returned false" else "720p camera publish returned false"
                track == null -> if (fullHd) "1080p camera left no local video track" else "720p camera left no local video track"
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
    }

    private fun localCameraTrack(room: Room): LocalVideoTrack? =
        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack

    private fun applyTorch() {
        val cam = camera ?: return
        val enable = _state.value.torch && !_state.value.frontCamera && cam.cameraInfo.hasFlashUnit()
        runCatching { cam.cameraControl.enableTorch(enable) }
    }

    private fun listen(room: Room) {
        eventsJob?.cancel()
        eventsJob = scope.launch {
            try {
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
                        is RoomEvent.LocalTrackSubscribed,
                        is RoomEvent.TrackPublished, is RoomEvent.TrackUnpublished,
                        is RoomEvent.TrackPublicationFailed -> refreshTracks(room)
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    private fun refreshTracks(room: Room) {
        try {
            val publication = room.localParticipant.getTrackPublication(Track.Source.CAMERA)
            val local = publication?.track as? VideoTrack
            val remotes = mutableMapOf<String, VideoTrack>()
            room.remoteParticipants.values.forEach { p ->
                val track = p.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                val key = p.identity?.value ?: p.sid.value
                if (track != null) remotes[key] = track
            }
            val micPub = room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)
            val connecting = _state.value.link == LiveLinkState.Connecting
            _state.value = _state.value.copy(
                localVideo = local,
                remoteVideo = remotes,
                participantCount = 1 + room.remoteParticipants.size,
                localPreview = when {
                    connecting -> LiveLogic.localPreviewWhileConnecting()
                    local != null -> false
                    _state.value.cameraOn -> true
                    else -> _state.value.localPreview
                },
                previewActive = if (connecting) _state.value.previewActive else _state.value.cameraOn && local == null,
                micOn = if (micPub != null) micPub.muted != true else _state.value.micOn,
                error = if (local != null) null else _state.value.error
            )
        } catch (_: Throwable) {
        }
    }

    private fun mapQuality(q: ConnectionQuality) = when (q) {
        ConnectionQuality.EXCELLENT -> LiveQuality.Excellent
        ConnectionQuality.GOOD -> LiveQuality.Good
        ConnectionQuality.POOR -> LiveQuality.Poor
        ConnectionQuality.LOST -> LiveQuality.Lost
        else -> LiveQuality.Unknown
    }

    private suspend fun runLive(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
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
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    DisposableEffect(enabled, front, lifecycleOwner) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        fun unbindQuietly() {
            boundCamera = null
            engine.bindPreviewCamera(null, front)
            runCatching { provider?.unbindAll() }
        }
        if (!enabled) {
            unbindQuietly()
            return@DisposableEffect onDispose { unbindQuietly() }
        }
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val listener = Runnable {
            if (disposed) return@Runnable
            try {
                val p = future.get()
                if (disposed) {
                    runCatching { p.unbindAll() }
                    return@Runnable
                }
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                val cam = p.bindToLifecycle(lifecycleOwner, selector, preview)
                if (disposed) {
                    runCatching { p.unbindAll() }
                    return@Runnable
                }
                boundCamera = cam
                engine.bindPreviewCamera(cam, front)
                engine.setTorch(torch)
            } catch (_: Throwable) {
            }
        }
        future.addListener(listener, executor)
        onDispose {
            disposed = true
            unbindQuietly()
        }
    }
    LaunchedEffect(torch, boundCamera, front) {
        val cam = boundCamera ?: return@LaunchedEffect
        runCatching {
            cam.cameraControl.enableTorch(torch && !front && cam.cameraInfo.hasFlashUnit())
        }
        engine.setTorch(torch)
    }
    AndroidView(factory = { previewView }, modifier = modifier.fillMaxSize())
}

/** Soft Bone / warm-white screen fill so the front camera can light a face without an LED. */
@Composable
internal fun LiveFrontFillLight(enabled: Boolean, modifier: Modifier = Modifier) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = (view.context as? Activity)?.window
        val attrs = window?.attributes
        val previous = attrs?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (enabled && window != null && attrs != null) {
            attrs.screenBrightness = 1f
            window.attributes = attrs
        }
        onDispose {
            if (window != null && attrs != null) {
                attrs.screenBrightness = previous
                window.attributes = attrs
            }
        }
    }
    if (!enabled) return
    val glow = Color(0xFFFFF4E4)
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(56.dp)
                .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.72f), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, glow.copy(alpha = 0.72f))))
        )
        Box(
            Modifier.align(Alignment.CenterStart).width(42.dp).fillMaxHeight()
                .background(Brush.horizontalGradient(listOf(glow.copy(alpha = 0.62f), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.CenterEnd).width(42.dp).fillMaxHeight()
                .background(Brush.horizontalGradient(listOf(Color.Transparent, glow.copy(alpha = 0.62f))))
        )
        Box(
            Modifier.fillMaxSize().padding(6.dp)
                .border(10.dp, OrbitBone.copy(alpha = 0.42f))
        )
        Box(
            Modifier.fillMaxSize().padding(16.dp)
                .border(18.dp, glow.copy(alpha = 0.22f))
        )
    }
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
                runCatching {
                    room.initVideoRenderer(this)
                    setMirror(mirror)
                    track.addRenderer(this)
                }
            }
        },
        update = { view ->
            runCatching { view.setMirror(mirror) }
        },
        onRelease = { view ->
            runCatching { track.removeRenderer(view) }
            runCatching { view.release() }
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
