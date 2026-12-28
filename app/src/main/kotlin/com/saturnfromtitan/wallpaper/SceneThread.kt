package com.saturnfromtitan.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Animates the scene on its own thread. Used by both the wallpaper and the control screen.
 * Public functions are called from the main thread; everything else runs on the GL thread.
 */
internal class SceneThread(context: Context) :
    SharedPreferences.OnSharedPreferenceChangeListener, TerrainStore.Listener {

    private val context = context.applicationContext
    private val prefs = Prefs.open(this.context)
    private val schemes = Prefs.schemes(this.context.assets)
    private val store = TerrainStore.get(this.context)
    private val renderer = SceneRenderer(this.context.assets, store)
    private val thread = HandlerThread("titan-gl").apply { start() }
    private val gl = Handler(thread.looper)

    private var visible = false
    private var holder: SurfaceHolder? = null
    private var width = 0
    private var height = 0

    private var frames = 0
    private var failures = 0
    private var lastFrame = 0L
    private var frameGap = 1000L / FPS
    private var smoothUntil = 0L
    private var swayUntil = 0L

    /** What is on screen now. It eases toward [target], so changes glide instead of jumping. */
    private val look = Look()
    private val target = Look()
    private var turnDegrees = 0f
    private var turnTarget = 0f
    private var parallax = 0f
    private var parallaxTarget = 0f
    private var cloudSpeed = 0f

    private var offset = 0f
    private var offsetTarget = 0f

    private val tiltTracker = TiltTracker()
    private var leanX = 0f
    private var leanY = 0f
    private var leanStrength = 0f
    private var sensing = false
    private var batterySaver = false
    private var screenTurn = 0

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) =
            tiltTracker.onReading(event.values, event.timestamp, screenTurn)

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!visible || holder == null) return
            val start = SystemClock.uptimeMillis()
            draw(start)
            gl.removeCallbacks(this)
            // Swipes need a higher frame rate than drifting clouds do.
            val gap = if (start < smoothUntil) 1000L / FPS_SWIPE else frameGap
            gl.postAtTime(this, max(start + gap, SystemClock.uptimeMillis() + 1))
        }
    }

    // Keep this below every property: the GL thread and the listeners start using them from here on.
    init {
        gl.post {
            readPrefs()
            ease(1f)
        }
        prefs.registerOnSharedPreferenceChangeListener(this)
        store.add(this)
        store.request(Prefs.shape(prefs))
    }

    // ---- main thread

    fun setSurface(newHolder: SurfaceHolder, newWidth: Int, newHeight: Int) {
        gl.post {
            renderer.releaseSurface()
            holder = newHolder.takeIf { newWidth > 0 && newHeight > 0 }
            width = newWidth
            height = newHeight
            failures = 0
            updateSensor()
            if (holder != null) draw(SystemClock.uptimeMillis())
            restart()
        }
    }

    /** Blocks until the GL thread has let go of the surface, which dies when the caller returns. */
    fun clearSurface() = runAndWait {
        holder = null
        updateSensor()
        gl.removeCallbacks(frame)
        renderer.releaseSurface()
    }

    fun setVisible(value: Boolean) {
        gl.post {
            visible = value
            lastFrame = 0
            checkBatterySaver()
            restart()
        }
    }

    /** Home-screen position, -1 (first page) to 1 (last page). */
    fun setOffset(value: Float) {
        gl.post {
            val wanted = value.coerceIn(-1f, 1f)
            if (wanted == offsetTarget) return@post
            offsetTarget = wanted
            smoothUntil = SystemClock.uptimeMillis() + 300
            restart() // respond now rather than at the next slow frame
        }
    }

    /** Swings the view from side to side for a moment, to show the parallax setting. */
    fun sway() {
        gl.post {
            val now = SystemClock.uptimeMillis()
            swayUntil = if (now >= swayUntil) now + SWAY_MS else max(swayUntil, now + SWAY_MS / 2)
        }
    }

    fun stop() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        store.remove(this)
        runAndWait {
            visible = false
            holder = null
            updateSensor()
            renderer.release()
        }
        thread.quitSafely()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
        store.request(Prefs.shape(prefs)) // does nothing unless the mountains changed
        gl.post { readPrefs() }
    }

    override fun onTerrain(picture: TerrainBuilder.Picture) {
        gl.post {
            // While hidden, don't hold on to the pictures; fetch them when next visible.
            renderer.setTerrain(picture.takeIf { visible && holder != null })
        }
    }

    // ---- GL thread

    private fun restart() {
        gl.removeCallbacks(frame)
        if (visible && holder != null) gl.post(frame)
    }

    private fun readPrefs() {
        fun percent(key: String) = Prefs.get(prefs, key) / 100f
        fun strength(key: String) = Prefs.get(prefs, key) / 50f // the middle of the slider is 1
        fun degrees(key: String) = Prefs.get(prefs, key).toFloat()

        val scheme = Prefs.scheme(schemes, prefs)
        scheme.rgb.copyInto(target.palette)
        target.white = scheme.planetWhite
        target.hue = degrees(Prefs.TINT).toRadians()
        target.distance = percent(Prefs.DISTANCE)
        target.height = percent(Prefs.HEIGHT)
        turnTarget = degrees(Prefs.TURN)
        target.tilt = degrees(Prefs.TILT).toRadians()
        target.snow = percent(Prefs.SNOW)
        target.clouds = percent(Prefs.CLOUDS)
        target.soft = percent(Prefs.SOFT)
        target.weave = percent(Prefs.WEAVE)
        cloudSpeed = strength(Prefs.SPEED)
        parallaxTarget = strength(Prefs.PARALLAX)
        leanStrength = strength(Prefs.LEAN)
        updateSensor()
    }

    /** Moves everything the fraction [k] of the way to its target. */
    private fun ease(k: Float) {
        fun toward(from: Float, to: Float) = from + (to - from) * k

        for (i in look.palette.indices) look.palette[i] = toward(look.palette[i], target.palette[i])
        look.white = toward(look.white, target.white)
        look.hue = toward(look.hue, target.hue)
        look.distance = toward(look.distance, target.distance)
        look.height = toward(look.height, target.height)
        look.tilt = toward(look.tilt, target.tilt)
        look.clouds = toward(look.clouds, target.clouds)
        look.snow = toward(look.snow, target.snow)
        look.soft = toward(look.soft, target.soft)
        look.weave = toward(look.weave, target.weave)
        parallax = toward(parallax, parallaxTarget)

        val apart = (turnTarget - turnDegrees) % 360f
        val shortWay = when {
            apart > 180f -> apart - 360f
            apart < -180f -> apart + 360f
            else -> apart
        }
        turnDegrees = (turnDegrees + shortWay * k) % 360f
        look.turn = turnDegrees.toRadians()
    }

    private fun draw(now: Long) {
        val holder = holder ?: return
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.1f)
        lastFrame = now
        look.time += dt
        look.wind += dt * cloudSpeed
        ease(min(1f, dt * 6f))
        moveView(now, dt)

        if (++frames % 300 == 0) checkBatterySaver()
        if (failures >= 5) return // GL is unusable on this surface; don't spin
        try {
            renderer.draw(holder, width, height, look)
            failures = 0
        } catch (e: Exception) {
            failures++
            Log.w("TitanWallpaper", "Frame failed, rebuilding GL", e)
            renderer.release()
        }
    }

    /** Works out the parallax from the home-screen page and the way the phone is held. */
    private fun moveView(now: Long, dt: Float) {
        if (now < swayUntil) {
            val left = (swayUntil - now) / SWAY_MS.toFloat()
            offsetTarget = sin((1f - left) * 4f * PI.toFloat()) * min(1f, left * 3f)
        } else if (swayUntil != 0L) {
            swayUntil = 0
            offsetTarget = 0f
        }
        offset += (offsetTarget - offset) * (1f - exp(-dt * 16f))
        if (abs(offsetTarget - offset) > 0.001f) smoothUntil = now + 300

        val follow = 1f - exp(-dt * 9f)
        leanX += (tiltTracker.x - leanX) * follow
        leanY += (tiltTracker.y - leanY) * follow
        if (abs(tiltTracker.x - leanX) + abs(tiltTracker.y - leanY) > 0.08f) smoothUntil = now + 200

        // The near rocks travel 0.3 screen widths; never pan past the edge of the picture.
        val halfWidth = width / 2f
        val halfView = halfWidth / max(halfWidth, min(width.toFloat(), height * 0.62f))
        val room = (Terrain.HALF - 0.01f - halfView) / 0.30f
        val pan = offset * min(parallax, room) + leanX * leanStrength * 0.22f
        look.pan = max(-room, min(room, pan))
        look.lift = leanY * leanStrength * 0.022f
    }

    private fun checkBatterySaver() {
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        batterySaver = power?.isPowerSaveMode == true
        frameGap = 1000L / (if (batterySaver) FPS_SAVER else FPS)
        updateSensor()
    }

    /** Listens to the motion sensor only while the scene is on screen and the effect is in use. */
    private fun updateSensor() {
        val want = visible && holder != null && leanStrength > 0f && !batterySaver
        if (want) {
            val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            @Suppress("DEPRECATION") // its replacement needs a visual context, which a wallpaper lacks before Android 11
            screenTurn = windows.defaultDisplay.rotation
        }
        if (want == sensing) return
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        tiltTracker.reset()
        if (want) {
            // Uses the first of these the phone has.
            intArrayOf(
                Sensor.TYPE_GAME_ROTATION_VECTOR,
                Sensor.TYPE_ROTATION_VECTOR,
                Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
            ).any { kind ->
                val sensor: Sensor? = sensors.getDefaultSensor(kind)
                sensor != null && sensors.registerListener(sensorListener, sensor, 33000, gl)
            }
        } else {
            sensors.unregisterListener(sensorListener)
        }
        sensing = want
    }

    private fun runAndWait(work: () -> Unit) {
        val done = CountDownLatch(1)
        val posted = gl.post {
            try {
                work()
            } finally {
                done.countDown()
            }
        }
        if (!posted) return
        try {
            done.await(2, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private companion object {
        const val FPS = 30
        const val FPS_SAVER = 15
        const val FPS_SWIPE = 60
        const val SWAY_MS = 3500L

        fun Float.toRadians() = this * (PI.toFloat() / 180f)
    }
}
