package com.devbangs.orbit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Draws camera frames through the chosen look, then onto each CameraX output surface. */
internal class CameraLookGl {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private val windows = HashMap<Surface, EGLSurface>()

    var oesTexture = 0
        private set
    private var width = 0
    private var height = 0
    private var work: Target? = null
    private var scratch: Target? = null
    private var soft: Target? = null
    private var tiny: Target? = null
    /** A quarter of the size, for the room behind a person. */
    private var far: Target? = null
    private val spares = HashMap<Int, Target>()
    private var masked: ByteBuffer? = null
    private var maskTex = 0
    private var stickerTex = 0
    private var programs = HashMap<String, Program>()
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val upsideDown = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 1f, 0f); Matrix.scaleM(it, 0, 1f, -1f, 1f) }
    private val quad = quadBuffer()
    private var ready = false

    fun init() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, n, 0)
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        makeCurrent(pbuffer)
        oesTexture = genTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        maskTex = genTexture(GLES20.GL_TEXTURE_2D)
        stickerTex = upload(sunglasses())
        programs[CameraLookShaders.OES] = Program(CameraLookShaders.VERTEX, CameraLookShaders.OES)
        programs[CameraLookShaders.COPY] = Program(CameraLookShaders.VERTEX, CameraLookShaders.COPY)
        programs[CameraLookShaders.WARM] = Program(CameraLookShaders.VERTEX, CameraLookShaders.WARM)
        programs[CameraLookShaders.MONO] = Program(CameraLookShaders.VERTEX, CameraLookShaders.MONO)
        programs[CameraLookShaders.BLUR] = Program(CameraLookShaders.VERTEX, CameraLookShaders.BLUR)
        programs[CameraLookShaders.SMOOTH] = Program(CameraLookShaders.VERTEX, CameraLookShaders.SMOOTH)
        programs[CameraLookShaders.CUT] = Program(CameraLookShaders.VERTEX, CameraLookShaders.CUT)
        programs[CameraLookShaders.PERSON] = Program(CameraLookShaders.VERTEX, CameraLookShaders.PERSON)
        programs[CameraLookShaders.STICKER] = Program(CameraLookShaders.VERTEX, CameraLookShaders.STICKER)
        check(config != null && context != EGL14.EGL_NO_CONTEXT && programs.values.all { it.works }) { "This phone can't draw looks." }
        ready = true
    }

    fun setSize(w: Int, h: Int) {
        if (w == width && h == height && work != null) return
        width = w
        height = h
        forget()
        work = Target(w, h)
        scratch = Target(w, h)
        soft = Target((w / 2).coerceAtLeast(2), (h / 2).coerceAtLeast(2))
        far = Target((w / 4).coerceAtLeast(2), (h / 4).coerceAtLeast(2))
        tiny = null
        masked = null
    }

    fun makeCurrentOffscreen() = makeCurrent(pbuffer)

    fun copyCamera(texMatrix: FloatArray) {
        val dest = work ?: return
        dest.bind()
        draw(programs.getValue(CameraLookShaders.OES), oesTexture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texMatrix)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    fun apply(look: CameraLook, time: Float, found: Found?) {
        val src = work ?: return
        val tmp = scratch ?: return
        val face = found?.face?.let { CameraLookMath.shape(it, src.w, src.h) }
        when (look) {
            CameraLook.None -> Unit
            CameraLook.Warm -> grade(src, tmp, CameraLookShaders.WARM, time)
            CameraLook.Mono -> grade(src, tmp, CameraLookShaders.MONO, time)
            CameraLook.Smooth -> if (face != null) smooth(src, tmp, face)
            // Until the person is found nothing is blurred, or everybody would start as a smudge.
            CameraLook.BlurBg -> found?.mask?.let { blurRoom(src, tmp, it, found.maskW, found.maskH) }
            CameraLook.Shades -> if (face != null) drawShades(src, face)
        }
    }

    /** [timeNs] is when the lens saw this picture. Without it Android writes down when it was drawn, and every recording would be behind its sound. */
    fun drawTo(surface: Surface, transform: FloatArray, timeNs: Long) = show(surface, timeNs) {
        draw(programs.getValue(CameraLookShaders.COPY), (work ?: return@show).texture, GLES20.GL_TEXTURE_2D, transform)
    }

    /** The camera's own picture, untouched. */
    fun passOn(surface: Surface, transform: FloatArray, timeNs: Long) = show(surface, timeNs) {
        draw(programs.getValue(CameraLookShaders.OES), oesTexture, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, transform)
    }

    private inline fun show(surface: Surface, timeNs: Long, paint: () -> Unit) {
        val window = windows.getOrPut(surface) {
            EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        }
        if (window == EGL14.EGL_NO_SURFACE) return
        makeCurrent(window)
        val size = IntArray(2)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, size, 0)
        EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, size, 1)
        GLES20.glViewport(0, 0, size[0].coerceAtLeast(1), size[1].coerceAtLeast(1))
        paint()
        EGLExt.eglPresentationTimeANDROID(display, window, timeNs)
        EGL14.eglSwapBuffers(display, window)
        makeCurrent(pbuffer)
    }

    fun drop(surface: Surface) {
        windows.remove(surface)?.let { EGL14.eglDestroySurface(display, it) }
    }

    /** A small copy in the picture's own proportions, [longest] on its longer side, the right way up. */
    fun readTiny(longest: Int): Bitmap? {
        val src = work ?: return null
        val w = (longest * src.w / maxOf(src.w, src.h)).coerceAtLeast(2); val h = (longest * src.h / maxOf(src.w, src.h)).coerceAtLeast(2)
        val into = tiny?.takeIf { it.w == w && it.h == h } ?: Target(w, h).also { tiny?.delete(); tiny = it }
        // By way of the half, so thin lines don't flicker in something this much smaller.
        val half = soft ?: return null
        half.bind()
        draw(programs.getValue(CameraLookShaders.COPY), src.texture, GLES20.GL_TEXTURE_2D, identity)
        into.bind()
        draw(programs.getValue(CameraLookShaders.COPY), half.texture, GLES20.GL_TEXTURE_2D, upsideDown)
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        buf.rewind()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buf) }
    }

    private fun forget() {
        listOf(work, scratch, soft, far, tiny).forEach { it?.delete() }
        spares.values.forEach { it.delete() }
        spares.clear()
        work = null; scratch = null; soft = null; far = null; tiny = null
    }

    fun uploadMask(bytes: ByteBuffer, w: Int, h: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTex)
        bytes.rewind()
        // A row of a mask can have any length.
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, w, h, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, bytes)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    fun release() {
        if (!ready) return
        windows.values.forEach { EGL14.eglDestroySurface(display, it) }
        windows.clear()
        forget()
        programs.values.forEach { it.delete() }
        programs.clear()
        GLES20.glDeleteTextures(3, intArrayOf(oesTexture, maskTex, stickerTex), 0)
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, pbuffer)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
        ready = false
    }

    private fun grade(src: Target, tmp: Target, shader: String, time: Float) {
        tmp.bind()
        val program = programs.getValue(shader)
        program.use()
        program.matrix(identity)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, src.texture)
        GLES20.glUniform1i(program.loc("uPicture"), 0)
        if (shader == CameraLookShaders.MONO) GLES20.glUniform1f(program.loc("uTime"), time)
        drawQuad(program)
        blit(tmp, src)
    }

    private fun smooth(src: Target, tmp: Target, face: FaceShape) {
        val small = soft ?: return
        small.bind()
        draw(programs.getValue(CameraLookShaders.COPY), src.texture, GLES20.GL_TEXTURE_2D, identity)
        blur(small)
        tmp.bind()
        val program = programs.getValue(CameraLookShaders.SMOOTH)
        program.use()
        program.matrix(identity)
        bind2d(0, src.texture, program, "uPicture")
        bind2d(1, small.texture, program, "uSoft")
        GLES20.glUniform2f(program.loc("uSize"), src.w.toFloat(), src.h.toFloat())
        // The graphics count upwards from the bottom, everything that was found counts down from the top.
        GLES20.glUniform2f(program.loc("uMiddle"), face.middle.x, src.h - face.middle.y)
        GLES20.glUniform2f(program.loc("uRight"), face.right.x, -face.right.y)
        GLES20.glUniform2f(program.loc("uReach"), face.across, face.along)
        drawQuad(program)
        blit(tmp, src)
    }

    /** The room without the person in it is blurred, so nobody gets a glow in the colour of their own clothes. */
    private fun blurRoom(src: Target, tmp: Target, mask: ByteBuffer, maskW: Int, maskH: Int) {
        val half = soft ?: return
        val small = far ?: return
        if (mask !== masked) { uploadMask(mask, maskW, maskH); masked = mask }
        half.bind()
        val cut = programs.getValue(CameraLookShaders.CUT)
        cut.use()
        cut.matrix(identity)
        bind2d(0, src.texture, cut, "uPicture")
        bind2d(1, maskTex, cut, "uMask")
        drawQuad(cut)
        small.bind()
        draw(programs.getValue(CameraLookShaders.COPY), half.texture, GLES20.GL_TEXTURE_2D, identity)
        repeat(3) { blur(small) }
        tmp.bind()
        val program = programs.getValue(CameraLookShaders.PERSON)
        program.use()
        program.matrix(identity)
        bind2d(0, src.texture, program, "uPicture")
        bind2d(1, small.texture, program, "uSoft")
        bind2d(2, maskTex, program, "uMask")
        drawQuad(program)
        blit(tmp, src)
    }

    private fun blur(target: Target) {
        // Kept from one picture to the next. Making it anew thirty times a second would wear a phone out.
        val other = spares.getOrPut(target.w) { Target(target.w, target.h) }
        val program = programs.getValue(CameraLookShaders.BLUR)
        other.bind()
        program.use()
        program.matrix(identity)
        bind2d(0, target.texture, program, "uPicture")
        GLES20.glUniform2f(program.loc("uStep"), 1f / target.w, 0f)
        drawQuad(program)
        target.bind()
        bind2d(0, other.texture, program, "uPicture")
        GLES20.glUniform2f(program.loc("uStep"), 0f, 1f / target.h)
        drawQuad(program)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun drawShades(src: Target, face: FaceShape) {
        src.bind()
        GLES20.glEnable(GLES20.GL_BLEND)
        // Android keeps the colour of a see-through spot already multiplied with how much of it is there.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val program = programs.getValue(CameraLookShaders.STICKER)
        program.use()
        program.matrix(identity)
        bind2d(0, stickerTex, program, "uPicture")
        val at = CameraLookMath.glasses(face).map { (it.x / src.w * 2f - 1f) to (1f - it.y / src.h * 2f) }
        val verts = floatBuffer(
            at[0].first, at[0].second, 0f, 0f,
            at[1].first, at[1].second, 1f, 0f,
            at[2].first, at[2].second, 0f, 1f,
            at[3].first, at[3].second, 1f, 1f
        )
        drawBuffer(program, verts)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun blit(from: Target, to: Target) {
        to.bind()
        draw(programs.getValue(CameraLookShaders.COPY), from.texture, GLES20.GL_TEXTURE_2D, identity)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun draw(program: Program, texture: Int, target: Int, matrix: FloatArray) {
        program.use()
        program.matrix(matrix)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texture)
        GLES20.glUniform1i(program.loc("uPicture"), 0)
        drawQuad(program)
    }

    private fun bind2d(unit: Int, texture: Int, program: Program, name: String) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(program.loc(name), unit)
    }

    private fun drawQuad(program: Program) = drawBuffer(program, quad)

    private fun drawBuffer(program: Program, buffer: FloatBuffer) {
        buffer.position(0)
        val pos = program.attrib("aPosition")
        val tex = program.attrib("aTexCoord")
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 16, buffer)
        buffer.position(2)
        GLES20.glEnableVertexAttribArray(tex)
        GLES20.glVertexAttribPointer(tex, 2, GLES20.GL_FLOAT, false, 16, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(pos)
        GLES20.glDisableVertexAttribArray(tex)
        buffer.position(0)
    }

    private fun makeCurrent(surface: EGLSurface) {
        EGL14.eglMakeCurrent(display, surface, surface, context)
    }

    private class Target(val w: Int, val h: Int) {
        val texture = genTexture(GLES20.GL_TEXTURE_2D)
        val fbo: Int
        init {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
            val ids = IntArray(1)
            GLES20.glGenFramebuffers(1, ids, 0)
            fbo = ids[0]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
        fun bind() {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(0, 0, w, h)
        }
        fun delete() {
            GLES20.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        }
    }

    private class Program(vertex: String, fragment: String) {
        val id: Int
        init {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
            id = GLES20.glCreateProgram()
            GLES20.glAttachShader(id, vs)
            GLES20.glAttachShader(id, fs)
            GLES20.glLinkProgram(id)
        }
        val works: Boolean get() = IntArray(1).also { GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, it, 0) }[0] == GLES20.GL_TRUE
        fun use() = GLES20.glUseProgram(id)
        fun loc(name: String) = GLES20.glGetUniformLocation(id, name)
        fun attrib(name: String) = GLES20.glGetAttribLocation(id, name)
        fun matrix(m: FloatArray) = GLES20.glUniformMatrix4fv(loc("uTexMatrix"), 1, false, m, 0)
        fun delete() = GLES20.glDeleteProgram(id)
    }

    companion object {
        private fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            return shader
        }

        private fun genTexture(target: Int): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            GLES20.glBindTexture(target, ids[0])
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            return ids[0]
        }

        private fun upload(bitmap: Bitmap): Int {
            val id = genTexture(GLES20.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            bitmap.recycle()
            return id
        }

        private fun sunglasses(): Bitmap {
            val bmp = Bitmap.createBitmap(512, 220, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(230, 11, 11, 12) }
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 18f
                color = android.graphics.Color.argb(255, 217, 255, 61)
            }
            val left = RectF(28f, 36f, 230f, 196f)
            val right = RectF(282f, 36f, 484f, 196f)
            canvas.drawRoundRect(left, 48f, 48f, fill)
            canvas.drawRoundRect(right, 48f, 48f, fill)
            canvas.drawRoundRect(left, 48f, 48f, rim)
            canvas.drawRoundRect(right, 48f, 48f, rim)
            canvas.drawRoundRect(RectF(220f, 92f, 292f, 124f), 12f, 12f, rim)
            return bmp
        }

        private fun quadBuffer() = floatBuffer(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f
        )

        private fun floatBuffer(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).also { it.position(0) }
    }
}
