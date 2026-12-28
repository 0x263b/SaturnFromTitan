package com.saturnfromtitan.wallpaper

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.view.SurfaceHolder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Everything the shaders need to know for one frame. Angles are in radians; see scene.frag and post.frag. */
internal class Look {
    var time = 20f
    var wind = 40f
    var pan = 0f
    var lift = 0f
    var distance = 0f
    var height = 0f
    var turn = 0f
    var tilt = 0f
    var clouds = 0f
    var snow = 0f
    var hue = 0f
    var white = 0f
    var soft = 0f
    var weave = 0f
    val palette = FloatArray(24)
}

/** Draws assets/scene.frag into a buffer, then paints that onto the screen with assets/post.frag. GL thread only. */
internal class SceneRenderer(private val assets: AssetManager, private val store: TerrainStore) {
    private val terrainTextures = IntArray(3)
    private var terrain: TerrainBuilder.Picture? = null
    private var reloadTerrain = false

    /** One triangle big enough to cover the whole screen. */
    private val triangle: FloatBuffer = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
        position(0)
    }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null

    private var scene: Program? = null
    private var post: Program? = null
    private var buffer = 0
    private var bufferTexture = 0
    private var bufferWidth = 0
    private var bufferHeight = 0

    fun draw(holder: SurfaceHolder, width: Int, height: Int, look: Look) {
        if (context == EGL14.EGL_NO_CONTEXT) createContext()
        if (surface == EGL14.EGL_NO_SURFACE) {
            surface = EGL14.eglCreateWindowSurface(display, config, holder.surface, intArrayOf(EGL14.EGL_NONE), 0)
                ?: EGL14.EGL_NO_SURFACE
            checkEgl(surface != EGL14.EGL_NO_SURFACE, "eglCreateWindowSurface")
        }
        checkEgl(EGL14.eglMakeCurrent(display, surface, surface, context), "eglMakeCurrent")
        if (scene == null) createPrograms()
        val scene = scene!!
        val post = post!!

        if (terrain == null && reloadTerrain) terrain = store.current()
        terrain?.let(::uploadTerrain)
        terrain = null
        reloadTerrain = false

        val scale = min(1f, MAX_SHORT_SIDE / min(width, height).toFloat())
        resizeBuffer(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffer)
        GLES20.glViewport(0, 0, bufferWidth, bufferHeight)
        GLES20.glUseProgram(scene.id)
        GLES20.glUniform2f(scene["u_res"], bufferWidth.toFloat(), bufferHeight.toFloat())
        GLES20.glUniform1f(scene["u_time"], look.time)
        GLES20.glUniform1f(scene["u_wind"], look.wind)
        GLES20.glUniform1f(scene["u_off"], look.pan)
        GLES20.glUniform1f(scene["u_lift"], look.lift)
        GLES20.glUniform1f(scene["u_dist"], look.distance)
        GLES20.glUniform1f(scene["u_height"], look.height)
        GLES20.glUniform1f(scene["u_turn"], look.turn)
        GLES20.glUniform1f(scene["u_tilt"], look.tilt)
        GLES20.glUniform1f(scene["u_cloud"], look.clouds)
        GLES20.glUniform1f(scene["u_snow"], look.snow)
        GLES20.glUniform1f(scene["u_hue"], look.hue)
        GLES20.glUniform1f(scene["u_white"], look.white)
        GLES20.glUniform3fv(scene["u_pal"], 8, look.palette, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glUseProgram(post.id)
        GLES20.glUniform2f(post["u_screen"], width.toFloat(), height.toFloat())
        GLES20.glUniform1f(post["u_soft"], look.soft)
        GLES20.glUniform1f(post["u_weave"], look.weave)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bufferTexture)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        checkEgl(EGL14.eglSwapBuffers(display, surface), "eglSwapBuffers")
    }

    /** Shows new mountains from the next frame. Null means fetch them from the store when next drawing. */
    fun setTerrain(picture: TerrainBuilder.Picture?) {
        terrain = picture
        reloadTerrain = picture == null
    }

    private fun uploadTerrain(picture: TerrainBuilder.Picture) {
        val pixels = ByteBuffer.allocateDirect(picture.width * picture.height * 4)
            .order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        picture.layers.forEachIndexed { i, layer ->
            pixels.clear()
            pixels.put(layer)
            pixels.position(0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2 + i)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, terrainTextures[i])
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, picture.width, picture.height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels,
            )
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    /** Drops the window surface but keeps the context, shaders and textures. */
    fun releaseSurface() {
        if (surface == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        surface = EGL14.EGL_NO_SURFACE
    }

    /** Drops everything; the next draw() rebuilds it. */
    fun release() {
        releaseSurface()
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        context = EGL14.EGL_NO_CONTEXT
        // The display is shared by every engine in this process, so it is not terminated here.
        EGL14.eglReleaseThread()
        scene = null
        post = null
        buffer = 0
        bufferTexture = 0
        bufferWidth = 0
        bufferHeight = 0
    }

    private fun createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        checkEgl(EGL14.eglInitialize(display, version, 0, version, 1), "eglInitialize")
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        checkEgl(EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0, "eglChooseConfig")
        config = found[0]
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        ) ?: EGL14.EGL_NO_CONTEXT
        checkEgl(context != EGL14.EGL_NO_CONTEXT, "eglCreateContext")
    }

    private fun createPrograms() {
        // Unit 0 is kept for the frame buffer; the scene's own images live on units 1-4, the canvas on 5.
        val post = Program(readText("post.frag"))
        GLES20.glUseProgram(post.id)
        GLES20.glUniform1i(post["u_pic"], 0)
        GLES20.glUniform1i(post["u_canvas"], 5)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE5)
        loadTile("canvas.png")

        val scene = Program(readText("scene.frag"))
        GLES20.glUseProgram(scene.id)
        GLES20.glUniform1i(scene["u_noise"], 1)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        loadTile("noise.png")
        listOf("u_far", "u_mid", "u_near").forEachIndexed { i, name ->
            GLES20.glUniform1i(scene[name], i + 2)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2 + i)
            terrainTextures[i] = createTexture(GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_LINEAR)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (terrain == null) reloadTerrain = true

        GLES20.glDisable(GLES20.GL_DITHER)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, triangle)
        this.post = post
        this.scene = scene // set last: it marks the set-up as finished
    }

    private fun readText(name: String) = assets.open(name).use { it.readBytes() }.decodeToString()

    private fun loadTile(name: String) {
        val options = BitmapFactory.Options().apply { inScaled = false }
        val image = assets.open(name).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Can't decode $name")
        createTexture(GLES20.GL_REPEAT, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, image, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        image.recycle()
    }

    private fun resizeBuffer(width: Int, height: Int) {
        if (width == bufferWidth && height == bufferHeight) return
        val id = IntArray(1)
        if (buffer == 0) {
            GLES20.glGenFramebuffers(1, id, 0)
            buffer = id[0]
        } else {
            id[0] = bufferTexture
            GLES20.glDeleteTextures(1, id, 0)
        }
        bufferTexture = createTexture(GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffer)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, bufferTexture, 0,
        )
        checkEgl(
            GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE, "framebuffer",
        )
        bufferWidth = width
        bufferHeight = height
    }

    /** Makes a texture and leaves it bound to the active unit. */
    private fun createTexture(wrap: Int, minFilter: Int): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrap)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, minFilter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        return id[0]
    }

    private fun checkEgl(ok: Boolean, what: String) {
        if (!ok) throw RuntimeException("$what failed, EGL error 0x${Integer.toHexString(EGL14.eglGetError())}")
    }

    /** A compiled shader pair. program["u_name"] is the location of that uniform. */
    private class Program(fragment: String) {
        val id: Int = GLES20.glCreateProgram()
        private val locations = HashMap<String, Int>()

        init {
            GLES20.glAttachShader(id, compile(GLES20.GL_VERTEX_SHADER, VERTEX))
            GLES20.glAttachShader(id, compile(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glBindAttribLocation(id, 0, "a_pos")
            GLES20.glLinkProgram(id)
            val ok = IntArray(1)
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw RuntimeException("Link: ${GLES20.glGetProgramInfoLog(id)}")
        }

        operator fun get(name: String): Int = locations.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) throw RuntimeException("Shader: ${GLES20.glGetShaderInfoLog(shader)}")
            return shader
        }
    }

    private companion object {
        /** Longest allowed short side of the render buffer. Lower = less battery, softer image. */
        const val MAX_SHORT_SIDE = 1080

        const val VERTEX = "attribute vec2 a_pos; void main(){ gl_Position = vec4(a_pos, 0.0, 1.0); }"
    }
}
