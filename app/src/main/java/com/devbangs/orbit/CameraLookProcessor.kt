package com.devbangs.orbit

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.util.concurrent.Executor

/**
 * CameraX effect that paints the chosen look onto both the preview and the recorded file.
 * Front-camera mirroring stays with CameraX: each output gets its own transform.
 */
internal class CameraLookProcessor(
    context: Context,
    private val pick: CameraLookPick,
) : SurfaceProcessor, SurfaceTexture.OnFrameAvailableListener {
    private val thread = HandlerThread("NalipoLookGl").also { it.start() }
    private val handler = Handler(thread.looper)
    val executor: Executor = Executor { command -> handler.post(command) }
    private val gl = CameraLookGl()
    private val tracker = CameraLookTracker(context)
    private val outputs = LinkedHashMap<SurfaceOutput, Surface>()
    private val released = HashSet<SurfaceTexture>()
    private val textureTransform = FloatArray(16)
    private val surfaceTransform = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var input: SurfaceTexture? = null
    private var rotation = 0
    private var frames = 0
    private var lastFrameAt = 0L
    @Volatile private var closed = false

    init {
        tracker.prepare()
        executor.execute {
            runCatching { gl.init() }
        }
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (closed) {
            request.willNotProvideSurface()
            return
        }
        gl.makeCurrentOffscreen()
        gl.setSize(request.resolution.width, request.resolution.height)
        val texture = SurfaceTexture(gl.oesTexture)
        texture.setDefaultBufferSize(request.resolution.width, request.resolution.height)
        val surface = Surface(texture)
        request.setTransformationInfoListener(executor) { info -> rotation = info.rotationDegrees }
        request.provideSurface(surface, executor) {
            texture.setOnFrameAvailableListener(null)
            released += texture
            texture.release()
            surface.release()
            if (input === texture) input = null
        }
        texture.setOnFrameAvailableListener(this, handler)
        input = texture
    }

    override fun onOutputSurface(output: SurfaceOutput) {
        if (closed) {
            output.close()
            return
        }
        val surface = output.getSurface(executor) {
            output.close()
            outputs.remove(output)?.let { gl.drop(it) }
        }
        outputs[output] = surface
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture) {
        if (closed || surfaceTexture in released) return
        gl.makeCurrentOffscreen()
        surfaceTexture.updateTexImage()
        surfaceTexture.getTransformMatrix(textureTransform)
        gl.copyCamera(textureTransform)
        val look = pick.current
        val now = SystemClock.uptimeMillis()
        val cost = if (lastFrameAt == 0L) 16L else now - lastFrameAt
        lastFrameAt = now
        frames++
        if ((look.needsFace || look.needsPerson) && frames % 2 == 0) {
            gl.readTiny(CameraLookMath.trackSide(maxOf(cost, tracker.lastCostMs)))?.let { tracker.submit(it, look, rotation) }
        }
        val mask = if (look.needsPerson) tracker.mask else null
        gl.apply(look, (now % 10_000L) / 1000f, tracker.oval, tracker.shades, mask, tracker.maskW, tracker.maskH)
        for ((output, surface) in outputs) {
            output.updateTransformMatrix(surfaceTransform, identity)
            gl.drawTo(surface, surfaceTransform)
        }
    }

    fun release() {
        executor.execute {
            if (closed) return@execute
            closed = true
            outputs.keys.toList().forEach { it.close() }
            outputs.clear()
            gl.release()
            tracker.release()
            thread.quitSafely()
        }
    }
}

internal class CameraLookEffect(
    processor: CameraLookProcessor,
    photo: Boolean,
) : CameraEffect(
    if (photo) PREVIEW else PREVIEW or VIDEO_CAPTURE,
    processor.executor,
    processor,
    { },
)

/** Lives with the camera screen: one processor, one chosen look, released when the screen leaves. */
internal class CameraLookSession(context: Context) {
    val pick = CameraLookPick()
    private val processor = CameraLookProcessor(context, pick)
    fun effect(photo: Boolean) = CameraLookEffect(processor, photo)
    fun release() = processor.release()
}
