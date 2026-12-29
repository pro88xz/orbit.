package com.devbangs.orbit

import android.os.SystemClock
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import io.livekit.android.RoomOptions
import io.livekit.android.audio.ScreenAudioCapturer
import io.livekit.android.events.DisconnectReason
import io.livekit.android.room.participant.AudioPresets
import io.livekit.android.room.participant.AudioTrackPublishDefaults
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.DataPublishReliability
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.LocalAudioTrackOptions
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.RemoteVideoTrack
import io.livekit.android.room.track.screencapture.ScreenCaptureParams
import io.livekit.android.room.track.video.CameraCapturerUtils
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import livekit.org.webrtc.AudioTrackSink
import livekit.org.webrtc.CameraXHelper
import livekit.org.webrtc.CameraXProvider
import livekit.org.webrtc.RendererCommon
import livekit.org.webrtc.getCameraX
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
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
import io.livekit.android.room.participant.VideoTrackPublishDefaults
import io.livekit.android.room.track.CameraPosition
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.LocalVideoTrackOptions
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoEncoding
import io.livekit.android.room.track.VideoPreset169
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
    /** False when the camera in use has no flash, or cannot be reached. The front camera lights the screen instead. */
    val torchReady: Boolean = true,
    val listening: Boolean = true,
    /** A phone nearby is feeding this live back into itself. */
    val howling: Boolean = false,
    val speakingIds: Set<String> = emptySet(),
    val remoteVideo: Map<String, VideoTrack> = emptyMap(),
    val remoteScreens: Map<String, VideoTrack> = emptyMap(),
    val present: Set<String> = emptySet(),
    /** Who may send a picture or a voice right now, so who really stands on the stage. Kept while reconnecting, so nobody jumps away and back. */
    val stage: Set<String> = emptySet(),
    /** Of those, whose microphone is off. */
    val silent: Set<String> = emptySet(),
    val localVideo: VideoTrack? = null,
    val sharingScreen: Boolean = false,
    val keysConfigured: Boolean = false,
    val error: String? = null
)

/** How large a camera picture is sent, and the smaller ones sent along for phones that show it smaller. Tried in order. */
internal class LivePictureSize private constructor(val preset: VideoPreset169, val bitrate: Int, val fps: Int, vararg smaller: VideoPreset169) {
    val also: List<VideoPreset169> = smaller.toList()

    companion object {
        val HOST = listOf(LivePictureSize(VideoPreset169.H1080, 3_000_000, 30, VideoPreset169.H720, VideoPreset169.H360), LivePictureSize(VideoPreset169.H720, 1_800_000, 30))
        /** A guest never fills a screen, and everyone watching receives all of them. */
        val GUEST = listOf(LivePictureSize(VideoPreset169.H540, 800_000, 24, VideoPreset169.H180), LivePictureSize(VideoPreset169.H360, 450_000, 24))
    }
}

/** A message from another phone in the live, and the account the server says sent it. */
internal data class LiveIncoming(val from: String, val signal: LiveSignal)

/**
 * One phone's part in a live: the connection, camera, microphone, screen and sound.
 *
 * Everything here runs on the main thread. [lock] keeps the steps that open, close or publish media from
 * overlapping, and [generation] lets a newer request or a disconnect make an older one give up.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
/** How long the camera and microphone get to start before the connection counts as broken. */
private const val START_LIMIT_MS = 30_000L

internal class LiveEngine(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()
    private var generation = 0

    private val _state = MutableStateFlow(LiveEngineState())
    val state: StateFlow<LiveEngineState> = _state

    /** Mic loudness, 0..1. Kept out of [state] because it changes many times a second. */
    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel

    private val _incoming = MutableSharedFlow<LiveIncoming>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val incoming: SharedFlow<LiveIncoming> = _incoming

    /** Sealed packets for this room. Whoever sent them, only [LiveSeal] can say whether they are Orbit's. */
    private val _sealed = MutableSharedFlow<ByteArray>(extraBufferCapacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val sealed: SharedFlow<ByteArray> = _sealed

    /** Fires when someone joins, so the host can send them what is on the live. */
    private val _joined = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val joined: SharedFlow<Unit> = _joined

    var room: Room? = null
        private set
    private var tokens: (suspend () -> LiveTokenReply)? = null
    private var publishing = false
    private var guest = false
    private var music = false
    private var opening = false
    private var droppedWhileOpening = false
    private var eventsJob: Job? = null
    private var recoverJob: Job? = null
    private var meterJob: Job? = null
    private var torchJob: Job? = null
    private var previewCamera: Camera? = null
    private var liveCamera: Camera? = null
    private var cameraProvider: CameraXProvider? = null
    private var screenAudio: ScreenAudioCapturer? = null
    private val ears = mutableMapOf<String, Ear>()
    private var micEar: Pair<LocalAudioTrack, AudioTrackSink>? = null
    @Volatile private var micHowling = false

    /**
     * The live camera must outlive the screen: a gaming host leaves Orbit to play. Tying it to the activity
     * would freeze the picture every time they did.
     */
    private val cameraLife = object : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    fun applyHostMedia(cameraOn: Boolean, micOn: Boolean, frontCamera: Boolean, torch: Boolean) {
        _state.update {
            it.copy(
                cameraOn = cameraOn, micOn = micOn, frontCamera = frontCamera, torch = torch,
                localPreview = true, previewActive = cameraOn
            )
        }
    }

    /**
     * A look at yourself while watching, before going on stage. Only this screen shows the picture and only the meter
     * hears the microphone. Someone who is on stage already has the real thing, so this does nothing then.
     */
    fun check(open: Boolean, camera: Boolean = false, mic: Boolean = false) {
        if (publishing) return
        checking = if (open) camera to mic else null
        _state.update { it.copy(previewActive = open && camera && it.cameraOn, torch = false) }
        if (open && mic && _state.value.micOn) startMicMeter(beside = true) else stopMicMeter()
    }

    /** What to take along to the stage. Nothing is sent yet. */
    fun choose(camera: Boolean = _state.value.cameraOn, mic: Boolean = _state.value.micOn) {
        if (publishing) return
        _state.update { it.copy(cameraOn = camera, micOn = mic) }
        checking?.let { (canCamera, canMic) -> check(true, canCamera, canMic) }
    }

    private var checking: Pair<Boolean, Boolean>? = null

    /** The longest side of a picture to ask for. Null for as large as it is drawn. */
    private val _cap = MutableStateFlow<Int?>(null)
    val cap: StateFlow<Int?> = _cap
    fun limit(to: Int?) { _cap.value = to }

    /** Somebody listens with the phone locked, and [LiveService] is what lets the sound go on. A new connection leaves it be. */
    var soundOnly = false

    /** Silent because nobody is there to hear it. Apart from [setListening], which is somebody's own choice and stays. */
    private var hushed = false
    fun hush(on: Boolean) {
        hushed = on
        ears.values.forEach { it.apply() }
    }

    // Joining and leaving

    /**
     * Joins the live and stays joined, asking for a fresh pass each time the connection has to be rebuilt.
     * Returns once connected, or once it is clear it will not work. The reason is then in [LiveEngineState.error].
     */
    suspend fun join(publish: Boolean, music: Boolean, guest: Boolean = false, tokens: suspend () -> LiveTokenReply) {
        recoverJob?.cancel()
        this.tokens = tokens
        this.publishing = publish
        this.guest = guest
        this.music = music
        run(++generation, recovering = false)
    }

    private suspend fun run(mine: Int, recovering: Boolean) {
        var attempt = 0
        while (mine == generation) {
            val problem = lock.withLock {
                if (mine != generation) return
                open(mine, recovering || attempt > 0)
            } ?: return
            val wait = LiveLogic.reconnectDelayMs(attempt++)
            if (wait == null) {
                failed(problem)
                return
            }
            delay(wait)
        }
    }

    private fun failed(message: String) {
        _state.update {
            it.copy(link = LiveLinkState.Failed, localPreview = publishing, previewActive = publishing && it.cameraOn, error = message)
        }
        if (publishing) startMicMeter()
    }

    /** One attempt. Returns null when there is nothing more to try, or what went wrong when it is worth another go. */
    private suspend fun open(mine: Int, recovering: Boolean): String? {
        closeRoom()
        // The meter and the live both need the microphone, and only one of them can have it.
        stopMicMeter()
        opening = true
        droppedWhileOpening = false
        _state.update {
            it.copy(
                link = if (recovering) LiveLinkState.Reconnecting else LiveLinkState.Connecting,
                localPreview = LiveLogic.localPreviewWhileConnecting(),
                previewActive = publishing && it.cameraOn,
                error = null
            )
        }
        var created: Room? = null
        try {
            val reply = tokens?.invoke() ?: return null
            if (mine != generation) return null
            val token = reply.token
            if (token == null) {
                if (reply.retry) return reply.error
                failed(reply.error)
                return null
            }
            if (LiveLogic.keysMissing(token)) {
                _state.update {
                    it.copy(
                        link = LiveLinkState.LocalPreview, localPreview = true, previewActive = publishing && it.cameraOn,
                        keysConfigured = false, error = null
                    )
                }
                if (publishing) startMicMeter()
                return null
            }
            _state.update { it.copy(keysConfigured = true) }
            if (publishing) useCameraX() else if (!soundOnly) LiveService.stop(appContext)
            created = createRoom()
            room = created
            listen(created)
            created.connect(LiveLogic.normalizeLiveKitUrl(token.url), token.token!!)
            if (mine != generation) return null
            var problem: String? = null
            if (publishing) {
                LiveService.start(appContext)
                val at = created
                // Its own job, because a connection that breaks right here may never answer, and nothing can wake it then.
                val going = scope.async {
                    val mic = publishMic(at)
                    (if (mine == generation && _state.value.cameraOn) publishCamera(at) else null) ?: mic
                }
                val end = SystemClock.elapsedRealtime() + START_LIMIT_MS
                try { while (going.isActive && !droppedWhileOpening && mine == generation && SystemClock.elapsedRealtime() < end) delay(100) }
                catch (e: CancellationException) { going.cancel(); throw e }
                if (mine != generation) { going.cancel(); return null }
                if (going.isActive) { going.cancel(); closeRoom(); return "The connection dropped" }
                problem = going.await()
            }
            if (droppedWhileOpening) return "The connection dropped"
            refreshTracks(created)
            val noPicture = publishing && _state.value.cameraOn && _state.value.localVideo == null
            _state.update {
                it.copy(link = LiveLinkState.Connected, localPreview = noPicture, previewActive = noPicture, error = problem)
            }
            return null
        } catch (e: CancellationException) {
            if (created != null && room === created) closeRoom()
            throw e
        } catch (t: Throwable) {
            if (mine != generation) return null
            closeRoom()
            return t.message ?: "Couldn't reach the live"
        } finally {
            opening = false
            // The connection was rebuilt under someone looking at themselves.
            checking?.let { (camera, mic) -> check(true, camera, mic) }
        }
    }

    /**
     * People on stage use Android's call audio, which cancels the echo of their own speaker. Viewers only
     * listen, so they get full-quality media audio.
     *
     * Automatic gain is off on purpose. It turns the mic up when the room is quiet, and that is what
     * drives a faint echo from a nearby phone up into a howl.
     */
    private fun createRoom(): Room = LiveKit.create(
        appContext,
        options = RoomOptions(
            // Each phone receives a picture as large as it is drawn, and none at all of someone it doesn't draw. A phone on
            // stage stops sending sizes nobody is watching. With four guests this is most of the data.
            adaptiveStream = true,
            dynacast = true,
            audioTrackCaptureDefaults = LocalAudioTrackOptions(
                noiseSuppression = !music,
                echoCancellation = true,
                autoGainControl = false,
                highPassFilter = !music,
                typingNoiseDetection = !music
            ),
            audioTrackPublishDefaults = AudioTrackPublishDefaults(
                audioBitrate = if (music) AudioPresets.MUSIC_HIGH_QUALITY.maxBitrate else AudioPresets.MUSIC.maxBitrate,
                dtx = !music
            )
        ),
        overrides = LiveKitOverrides(
            audioOptions = AudioOptions(
                audioOutputType = if (publishing) AudioType.CallAudioType() else AudioType.MediaAudioType()
            )
        )
    )

    fun disconnect() {
        generation++
        recoverJob?.cancel()
        recoverJob = null
        tokens = null
        closeRoom()
        stopMicMeter()
        LiveService.stop(appContext)
        previewCamera = null
        // Whoever turned the sound off wants it off when they come back, too.
        _state.value = LiveEngineState(listening = _state.value.listening)
    }

    private fun closeRoom() {
        val old = room
        room = null
        eventsJob?.cancel()
        eventsJob = null
        torchJob?.cancel()
        torchJob = null
        liveCamera = null
        runCatching { screenAudio?.releaseAudioResources() }
        screenAudio = null
        micEar?.let { (track, sink) -> runCatching { track.removeSink(sink) } }
        micEar = null
        micHowling = false
        ears.values.forEach { it.release() }
        ears.clear()
        if (old != null) {
            runCatching { old.disconnect() }
            runCatching { old.release() }
        }
        releaseCameraX()
        _state.update {
            it.copy(
                localVideo = null, remoteVideo = emptyMap(), remoteScreens = emptyMap(), present = emptySet(),
                speakingIds = emptySet(), sharingScreen = false, howling = false, quality = LiveQuality.Unknown
            )
        }
    }

    private fun onDropped(from: Room, reason: DisconnectReason) {
        if (room !== from || reason == DisconnectReason.CLIENT_INITIATED) return
        if (opening) { droppedWhileOpening = true; return }
        val final = LiveLogic.finalDropMessage(reason.name)
        if (final != null) {
            generation++
            closeRoom()
            failed(final)
            return
        }
        _state.update { it.copy(link = LiveLinkState.Reconnecting) }
        val mine = ++generation
        recoverJob?.cancel()
        recoverJob = scope.launch { run(mine, recovering = true) }
    }

    // Camera and light

    private fun useCameraX() {
        if (cameraProvider != null) return
        cameraLife.registry.currentState = Lifecycle.State.RESUMED
        val provider = CameraXHelper.createCameraProvider(cameraLife)
        if (!provider.isSupported(appContext)) return
        CameraCapturerUtils.registerCameraProvider(provider)
        cameraProvider = provider
    }

    private fun releaseCameraX() {
        cameraProvider?.let { runCatching { CameraCapturerUtils.unregisterCameraProvider(it) } }
        cameraProvider = null
        if (cameraLife.registry.currentState != Lifecycle.State.INITIALIZED) {
            cameraLife.registry.currentState = Lifecycle.State.CREATED
        }
    }

    fun bindPreviewCamera(camera: Camera?) {
        previewCamera = camera
        applyTorch()
    }

    suspend fun setCamera(on: Boolean) {
        _state.update {
            it.copy(cameraOn = on, torch = it.torch && on, previewActive = on && it.localVideo == null, localPreview = on && it.localPreview)
        }
        applyTorch()
        lock.withLock {
            val r = room ?: return
            // Taps can queue up here, so act on the latest wish and not on the tap that got us in.
            val problem = if (_state.value.cameraOn) publishCamera(r) else {
                quietly { r.localParticipant.setCameraEnabled(false) }
                null
            }
            if (room !== r) return
            refreshTracks(r)
            val noPicture = _state.value.cameraOn && _state.value.localVideo == null
            _state.update { it.copy(localPreview = noPicture, previewActive = noPicture, error = problem) }
        }
    }

    suspend fun flipCamera() {
        val next = !_state.value.frontCamera
        _state.update { it.copy(frontCamera = next) }
        lock.withLock {
            val r = room ?: return
            val wanted = if (_state.value.frontCamera) CameraPosition.FRONT else CameraPosition.BACK
            val track = localCameraTrack(r) ?: return
            if (track.options.position != wanted) quietly { track.switchCamera(position = wanted) }
        }
    }

    fun setTorch(on: Boolean) {
        _state.update { it.copy(torch = on) }
        applyTorch()
    }

    /** The light belongs to whichever camera is open: the preview's before going live, the live one after. */
    private fun applyTorch() {
        val s = _state.value
        val camera = liveCamera ?: previewCamera
        val flash = camera != null && runCatching { camera.cameraInfo.hasFlashUnit() }.getOrDefault(false)
        if (camera != null && flash) {
            runCatching { camera.cameraControl.enableTorch(s.torch && s.cameraOn && !s.frontCamera) }
        }
        _state.update { it.copy(torchReady = it.frontCamera || camera == null || flash) }
    }

    /** CameraX hands over a new camera on every flip or restart, and each one starts with its light off. */
    private fun followLiveCamera(track: LocalVideoTrack) {
        torchJob?.cancel()
        val cameras = track.capturer.getCameraX()
        if (cameras == null) {
            // No CameraX on this phone, so the light on the back camera is out of reach.
            _state.update { it.copy(torchReady = it.frontCamera) }
            return
        }
        torchJob = scope.launch {
            cameras.collect { camera ->
                liveCamera = camera
                if (camera != null) applyTorch()
            }
        }
    }

    /** Null when the picture is out. The smaller size is for phones that cannot do the first. */
    private suspend fun publishCamera(room: Room): String? {
        _state.update { it.copy(previewActive = false) }
        // CameraX takes the camera over from the preview by itself. Without it the preview has to let go first.
        if (cameraProvider == null) delay(450)
        var problem: String? = null
        for ((n, size) in (if (guest) LivePictureSize.GUEST else LivePictureSize.HOST).withIndex()) {
            if (n > 0) {
                quietly { room.localParticipant.setCameraEnabled(false) }
                delay(400)
            }
            problem = tryCamera(room, _state.value.frontCamera, size)
            val track = localCameraTrack(room)
            if (problem == null && track != null) {
                followLiveCamera(track)
                return null
            }
        }
        return problem ?: "The camera didn't start"
    }

    private suspend fun tryCamera(room: Room, front: Boolean, size: LivePictureSize): String? = try {
        val position = if (front) CameraPosition.FRONT else CameraPosition.BACK
        val me = room.localParticipant
        me.videoTrackCaptureDefaults = LocalVideoTrackOptions(
            position = position,
            captureParams = size.preset.capture
        )
        me.videoTrackPublishDefaults = VideoTrackPublishDefaults(
            videoEncoding = VideoEncoding(maxBitrate = size.bitrate, maxFps = size.fps),
            simulcast = size.also.isNotEmpty(),
            videoCodec = "VP8",
            simulcastLayers = size.also.ifEmpty { null }
        )
        val published = me.setCameraEnabled(true)
        val track = localCameraTrack(room)
        // Turning the camera back on reuses the old track, which may face the other way by now.
        if (track != null && track.options.position != position) quietly { track.switchCamera(position = position) }
        if (published && track != null) null else "The camera didn't start"
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        t.message ?: "The camera didn't start"
    }

    private fun localCameraTrack(room: Room): LocalVideoTrack? =
        room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack

    // Sound

    suspend fun setMic(on: Boolean) {
        _state.update { it.copy(micOn = on) }
        lock.withLock { room?.let { publishMic(it) } }
    }

    private suspend fun publishMic(room: Room): String? {
        repeat(2) {
            var ok = false
            quietly { ok = room.localParticipant.setMicrophoneEnabled(_state.value.micOn) }
            if (ok) {
                watchMic(room)
                return null
            }
            delay(200)
        }
        return if (_state.value.micOn) "The microphone didn't start" else null
    }

    /** A viewer's own mute. It only affects this phone. */
    fun setListening(on: Boolean) {
        _state.update { it.copy(listening = on) }
        ears.values.forEach { it.apply() }
    }

    private fun micTrack(room: Room): LocalAudioTrack? =
        room.localParticipant.getTrackPublication(Track.Source.MICROPHONE)?.track as? LocalAudioTrack

    private fun watchMic(room: Room) {
        val track = micTrack(room) ?: return
        if (micEar?.first === track) return
        micEar?.let { (old, sink) -> runCatching { old.removeSink(sink) } }
        val guard = HowlGuard(if (music) HowlDetector.HOLD_MUSIC_MS else HowlDetector.HOLD_VOICE_MS)
        val sink = PcmSink { samples, count, rate ->
            // The host cannot silence someone else's speaker, but can be told that it is what they are hearing.
            guard.process(samples, count, rate)
            if (guard.tripped != micHowling) {
                micHowling = guard.tripped
                scope.launch(Dispatchers.Main) { refreshHowling() }
            }
            var peak = 0f
            for (i in 0 until count) peak = max(peak, abs(samples[i]))
            _micLevel.value = if (_state.value.micOn) peak.coerceIn(0f, 1f) else 0f
        }
        runCatching { track.addSink(sink) }
        micEar = track to sink
    }

    /** Listens to one voice before it reaches the speaker, and turns it down if it starts to howl. */
    private inner class Ear(val track: RemoteAudioTrack) {
        private val guard = HowlGuard(if (music) HowlDetector.HOLD_MUSIC_MS else HowlDetector.HOLD_VOICE_MS)
        @Volatile private var wanted = 1f
        private var applied = 1f
        private var heard = false
        private val sink = PcmSink { samples, count, rate ->
            val gain = guard.process(samples, count, rate)
            val howling = guard.tripped
            if (abs(gain - wanted) > 0.02f || (gain != wanted && (gain == 0f || gain == 1f)) || howling != heard) {
                wanted = gain
                heard = howling
                // Volume is set through WebRTC's own threads, so never from the audio thread itself.
                scope.launch(Dispatchers.Main) { apply(); refreshHowling() }
            }
        }

        val howling: Boolean get() = guard.tripped

        init {
            runCatching { track.addSink(sink) }
            apply()
        }

        fun apply() {
            val volume = if (_state.value.listening && !hushed) wanted else 0f
            if (volume == applied) return
            applied = volume
            runCatching { track.setVolume(volume.toDouble()) }
        }

        fun release() { runCatching { track.removeSink(sink) } }
    }

    private fun refreshHowling() {
        val now = micHowling || ears.values.any { it.howling }
        if (now != _state.value.howling) _state.update { it.copy(howling = now) }
    }

    /** Mic level before going live. Never runs alongside the live's own microphone. [beside] a live someone watches, it leaves out what the speaker plays. */
    fun startMicMeter(beside: Boolean = false) {
        if (meterJob?.isActive == true || (room != null && !beside)) return
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        meterJob = scope.launch(Dispatchers.IO) {
            val min = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return@launch
            val recorder = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2)
            }.getOrNull() ?: return@launch
            val buf = ShortArray(min)
            // Next to a live that is playing, leave out what comes from this phone's own speaker.
            val echo = if (beside) runCatching { AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
            try {
                recorder.startRecording()
                while (isActive) {
                    val n = recorder.read(buf, 0, buf.size)
                    var peak = 0
                    for (i in 0 until n) peak = max(peak, abs(buf[i].toInt()))
                    _micLevel.value = (peak / 32768f).coerceIn(0f, 1f)
                    delay(50)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                runCatching { echo?.release() }
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun stopMicMeter() {
        meterJob?.cancel()
        meterJob = null
        _micLevel.value = 0f
    }

    // Screen sharing

    /** [permission] is what Android returned when the host agreed to share. It works once. */
    @SuppressLint("MissingPermission")
    suspend fun startScreenShare(permission: Intent): Boolean = lock.withLock {
        val r = room ?: return false
        val ok = try {
            r.localParticipant.setScreenShareEnabled(
                true,
                ScreenCaptureParams(
                    mediaProjectionPermissionResultData = permission,
                    notificationId = LiveService.SCREEN_NOTIFICATION_ID,
                    notification = LiveService.notification(appContext, "Sharing your screen on Orbit"),
                    onStop = { scope.launch { stopScreenShare() } }
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
        if (ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Mixes the game's sound in with the host's voice. Games may opt out, and then only the voice goes out.
            runCatching {
                val screen = r.localParticipant.getTrackPublication(Track.Source.SCREEN_SHARE)?.track
                val audio = ScreenAudioCapturer.createFromScreenShareTrack(screen)
                if (audio != null) {
                    audio.gain = 0.6f
                    micTrack(r)?.setAudioBufferCallback(audio)
                    screenAudio = audio
                }
            }
        }
        refreshTracks(r)
        ok
    }

    suspend fun stopScreenShare() = lock.withLock {
        val r = room ?: return@withLock
        runCatching { micTrack(r)?.setAudioBufferCallback(null) }
        runCatching { screenAudio?.releaseAudioResources() }
        screenAudio = null
        quietly { r.localParticipant.setScreenShareEnabled(false) }
        refreshTracks(r)
    }

    // Messages between phones

    /** [to] is an account id, or null for everyone. [reliable] messages are resent if they get lost. */
    suspend fun send(message: String, to: String? = null, reliable: Boolean = true): Boolean {
        val r = room ?: return false
        if (_state.value.link != LiveLinkState.Connected) return false
        return try {
            r.localParticipant.publishData(
                message.toByteArray(),
                if (reliable) DataPublishReliability.RELIABLE else DataPublishReliability.LOSSY,
                LiveToolLogic.TOPIC,
                to?.let { listOf(Participant.Identity(it)) }
            ).isSuccess
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            false
        }
    }

    private fun listen(room: Room) {
        eventsJob?.cancel()
        eventsJob = scope.launch {
            room.events.collect { event ->
                try {
                    handle(room, event)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // One bad event must not stop the rest from being heard.
                }
            }
        }
    }

    private fun handle(room: Room, event: RoomEvent) {
        when (event) {
            is RoomEvent.Reconnecting -> _state.update { it.copy(link = LiveLinkState.Reconnecting) }
            is RoomEvent.Reconnected -> {
                if (!opening) _state.update { it.copy(link = LiveLinkState.Connected) }
                refreshTracks(room)
                _joined.tryEmit(Unit)
            }
            is RoomEvent.Disconnected -> onDropped(room, event.reason)
            is RoomEvent.ParticipantConnected -> { refreshTracks(room); _joined.tryEmit(Unit) }
            is RoomEvent.TrackSubscribed, is RoomEvent.TrackUnsubscribed,
            is RoomEvent.TrackMuted, is RoomEvent.TrackUnmuted,
            is RoomEvent.ParticipantDisconnected, is RoomEvent.LocalTrackSubscribed,
            is RoomEvent.TrackPublished, is RoomEvent.TrackUnpublished,
            is RoomEvent.TrackPublicationFailed -> refreshTracks(room)
            is RoomEvent.DataReceived -> {
                if (event.topic == LiveFeedLogic.TOPIC) _sealed.tryEmit(event.data)
                val from = event.participant?.identity?.value
                if (event.topic == LiveToolLogic.TOPIC && from != null) {
                    LiveToolLogic.decode(String(event.data), System.currentTimeMillis())?.let { _incoming.tryEmit(LiveIncoming(from, it)) }
                }
            }
            is RoomEvent.ConnectionQualityChanged ->
                if (event.participant == room.localParticipant) _state.update { it.copy(quality = LiveLogic.qualityFromLiveKit(event.quality.name)) }
            is RoomEvent.ActiveSpeakersChanged -> _state.update { s ->
                s.copy(speakingIds = event.speakers.mapNotNull { it.identity?.value }.toSet())
            }
            else -> Unit
        }
    }

    private fun refreshTracks(room: Room) {
        if (this.room !== room) return
        val video = mutableMapOf<String, VideoTrack>()
        val screens = mutableMapOf<String, VideoTrack>()
        val voices = mutableMapOf<String, RemoteAudioTrack>()
        val stage = mutableSetOf<String>()
        val silent = mutableSetOf<String>()
        room.remoteParticipants.values.forEach { p ->
            val who = p.identity?.value ?: return@forEach
            if (p.permissions?.canPublish == true || p.trackPublications.isNotEmpty()) stage += who
            if (!p.isMicrophoneEnabled) silent += who
            p.getTrackPublication(Track.Source.CAMERA)?.takeIf { !it.muted }?.let { pub -> (pub.track as? VideoTrack)?.let { video[who] = it } }
            (p.getTrackPublication(Track.Source.SCREEN_SHARE)?.track as? VideoTrack)?.let { screens[who] = it }
            p.audioTrackPublications.forEach { (pub, track) -> (track as? RemoteAudioTrack)?.let { voices[pub.sid] = it } }
        }
        (ears.keys - voices.keys).forEach { ears.remove(it)?.release() }
        voices.forEach { (sid, track) ->
            if (ears[sid]?.track !== track) {
                ears.remove(sid)?.release()
                ears[sid] = Ear(track)
            }
        }
        val mine = room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.takeIf { !it.muted }?.track as? VideoTrack
        val sharing = room.localParticipant.getTrackPublication(Track.Source.SCREEN_SHARE)?.track != null
        _state.update {
            it.copy(
                localVideo = mine, remoteVideo = video, remoteScreens = screens, sharingScreen = sharing, stage = stage, silent = silent,
                present = room.remoteParticipants.values.mapNotNull { p -> p.identity?.value }.toSet()
            )
        }
        refreshHowling()
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
}

/** Turns WebRTC's 16-bit sound into mono samples from -1 to 1. Called on an audio thread. */
private class PcmSink(private val onSamples: (FloatArray, Int, Int) -> Unit) : AudioTrackSink {
    private var mono = FloatArray(0)

    override fun onData(data: ByteBuffer, bitsPerSample: Int, sampleRate: Int, channels: Int, frames: Int, captureTimeMs: Long) {
        if (bitsPerSample != 16 || channels <= 0) return
        val pcm = data.duplicate().order(ByteOrder.LITTLE_ENDIAN).also { it.rewind() }.asShortBuffer()
        val count = min(frames, pcm.remaining() / channels)
        if (mono.size < count) mono = FloatArray(count)
        for (i in 0 until count) {
            var sum = 0
            for (c in 0 until channels) sum += pcm.get(i * channels + c)
            mono[i] = sum / (32768f * channels)
        }
        onSamples(mono, count, sampleRate)
    }
}

@Composable
internal fun LiveCameraPreview(
    engine: LiveEngine,
    front: Boolean,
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
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var mine: Preview? = null
        // Lets go of this preview only. unbindAll() here would also switch off the live camera that just took over.
        fun unbindQuietly() {
            engine.bindPreviewCamera(null)
            runCatching { mine?.let { provider?.unbind(it) } }
        }
        if (!enabled) return@DisposableEffect onDispose { }
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val listener = Runnable {
            if (disposed || !engine.state.value.previewActive) return@Runnable
            runCatching {
                val p = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                p.unbindAll()
                provider = p
                mine = preview
                engine.bindPreviewCamera(p.bindToLifecycle(lifecycleOwner, selector, preview))
            }
        }
        future.addListener(listener, executor)
        onDispose {
            disposed = true
            unbindQuietly()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier.fillMaxSize())
}

/** Soft Bone screen fill so the front camera can light a face without an LED. */
@Composable
internal fun LiveFrontFillLight(enabled: Boolean, modifier: Modifier = Modifier) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = (view.context as? Activity)?.window
        fun brightness(value: Float) {
            window?.attributes = window?.attributes?.also { it.screenBrightness = value }
        }
        if (enabled) brightness(1f)
        onDispose { if (enabled) brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
    if (!enabled) return
    val glow = OrbitBone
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
    modifier: Modifier = Modifier,
    /** Shows the whole picture with bars, for screens where the edges matter. */
    fit: Boolean = false
) {
    val room = engine.room
    if (room == null || track == null) {
        Box(modifier.background(OrbitVoid))
        return
    }
    val cap by engine.cap.collectAsState()
    val sight = remember(room, track) { arrayOfNulls<LiveSight>(1) }
    // A renderer belongs to one track. A new track, as after a reconnect, needs a new one or the picture freezes.
    key(room, track) {
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { context ->
                TextureViewRenderer(context).apply {
                    runCatching {
                        room.initVideoRenderer(this)
                        setScalingType(
                            if (fit) RendererCommon.ScalingType.SCALE_ASPECT_FIT else RendererCommon.ScalingType.SCALE_ASPECT_FILL
                        )
                        // A shared screen is never made smaller: what is written on it has to stay readable.
                        if (track is RemoteVideoTrack) LiveSight(this, cap.takeIf { !fit }).let { sight[0] = it; track.addRenderer(this, it) } else track.addRenderer(this)
                    }
                }
            },
            update = { view -> runCatching { view.setMirror(mirror) }; if (!fit) sight[0]?.limit(cap) },
            onRelease = { view ->
                runCatching { track.removeRenderer(view) }
                runCatching { view.release() }
            }
        )
    }
}

@Composable
internal fun LiveAudioWaveform(
    level: StateFlow<Float>,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val loud by level.collectAsState()
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        while (active) {
            phase += 0.18f
            delay(16)
        }
    }
    val energy = if (active) (0.18f + loud * 0.82f) else 0.12f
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
