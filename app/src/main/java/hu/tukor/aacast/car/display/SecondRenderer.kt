package hu.tukor.aacast.car.display

import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import hu.tukor.aacast.EventLog
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch

class SecondRenderer(
    private val output: Surface,
    private val outWidth: Int,
    private val outHeight: Int,
    layerCount: Int,
    private val onOutputLost: () -> Unit,
) {

    private inner class Layer {
        var textureId = 0
        lateinit var surfaceTexture: SurfaceTexture
        lateinit var surface: Surface
        val texMatrix = FloatArray(16)
        var area: Rect? = null
    }

    private val thread = HandlerThread("AACast-GL").apply { start() }
    private val handler = Handler(thread.looper)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private val layers = List(layerCount) { Layer() }
    private var released = false
    private var swapErrorLogged = false

    @Volatile
    var framesDelivered = false
        private set

    init {
        runOnGlThread { setup() }
    }

    fun inputSurface(layer: Int): Surface = layers[layer].surface

    fun setArea(layer: Int, area: Rect?, inputWidth: Int, inputHeight: Int) = runOnGlThread {
        if (released) return@runOnGlThread
        val target = layers[layer]
        target.area = area?.let(::Rect)
        if (area != null) target.surfaceTexture.setDefaultBufferSize(inputWidth, inputHeight)
        draw(updated = null)
    }

    fun release() {
        runOnGlThread {
            released = true
            layers.forEach {
                it.surfaceTexture.release()
                it.surface.release()
                GLES20.glDeleteTextures(1, intArrayOf(it.textureId), 0)
            }
            GLES20.glDeleteProgram(program)
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(eglDisplay, eglSurface)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        thread.quitSafely()
    }

    private fun setup() {
        val config = setupEgl()
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, output, intArrayOf(EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent" }
        // Non-blocking: if Android Auto is not taking frames right now, the frame is dropped instead of waiting.
        EGL14.eglSwapInterval(eglDisplay, 0)
        program = buildProgram()
        val textures = IntArray(layers.size)
        GLES20.glGenTextures(layers.size, textures, 0)
        layers.forEachIndexed { i, layer -> setupLayer(layer, textures[i]) }
    }

    private fun setupEgl(): EGLConfig? {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize" }
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(eglDisplay, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "eglChooseConfig"
        }
        val config = configs[0]
        eglContext = EGL14.eglCreateContext(
            eglDisplay, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        return config
    }

    private fun setupLayer(layer: Layer, textureId: Int) {
        layer.textureId = textureId
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        layer.surfaceTexture = SurfaceTexture(textureId).apply {
            setDefaultBufferSize(outWidth, outHeight)
            setOnFrameAvailableListener({ draw(updated = layer) }, handler)
        }
        layer.surface = Surface(layer.surfaceTexture)
    }

    private fun draw(updated: Layer?) {
        if (released) return
        if (updated != null) {
            updated.surfaceTexture.updateTexImage()
            updated.surfaceTexture.getTransformMatrix(updated.texMatrix)
        }
        GLES20.glViewport(0, 0, outWidth, outHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        bindQuad()
        layers.forEach(::drawLayer)
        swap()
    }

    private fun bindQuad() {
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, QUAD_POSITIONS)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, QUAD_TEX_COORDS)
    }

    private fun drawLayer(layer: Layer) {
        val area = layer.area ?: return
        GLES20.glViewport(area.left, outHeight - area.bottom, area.width(), area.height())
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, layer.textureId)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, layer.texMatrix, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun swap() {
        if (EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
            framesDelivered = true
            return
        }
        val error = EGL14.eglGetError()
        if (swapErrorLogged) return
        swapErrorLogged = true
        EventLog.log("Sending the picture to the car failed (EGL error 0x${Integer.toHexString(error)})")
        if (error == EGL14.EGL_BAD_SURFACE || error == EGL14.EGL_BAD_NATIVE_WINDOW) onOutputLost()
    }

    private fun buildProgram(): Int {
        fun compile(type: Int, source: String) = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, source)
            GLES20.glCompileShader(it)
        }
        return GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
            GLES20.glAttachShader(it, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER))
            GLES20.glLinkProgram(it)
        }
    }

    private fun runOnGlThread(block: () -> Unit) {
        val done = CountDownLatch(1)
        var error: Throwable? = null
        handler.post {
            try {
                block()
            } catch (t: Throwable) {
                error = t
            } finally {
                done.countDown()
            }
        }
        done.await()
        error?.let { throw IllegalStateException("OpenGL error", it) }
    }

    private companion object {
        val QUAD_POSITIONS: FloatBuffer = floatBuffer(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val QUAD_TEX_COORDS: FloatBuffer = floatBuffer(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)

        val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """.trimIndent()

        val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """.trimIndent()

        fun floatBuffer(vararg values: Float): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(values)
                position(0)
            }
    }
}
