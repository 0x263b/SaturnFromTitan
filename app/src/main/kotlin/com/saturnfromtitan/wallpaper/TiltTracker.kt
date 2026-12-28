package com.saturnfromtitan.wallpaper

import android.view.Surface
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Turns the phone's orientation into a small sideways and up-down lean, each -1..1.
 * However the phone is being held counts as level: that resting pose follows slowly, so the lean
 * always drifts back to the middle, whether the person is sitting up or lying down.
 */
internal class TiltTracker {
    /** Positive when the view should pan right. */
    var x = 0f
        private set

    /** Positive when the scene should sink. */
    var y = 0f
        private set

    private val rest = FloatArray(4) // unit quaternion, w last
    private var started = false
    private var last = 0L

    fun reset() {
        started = false
        x = 0f
        y = 0f
    }

    /** [v] is a rotation-vector sensor reading; [screenTurn] is Display.getRotation(). */
    fun onReading(v: FloatArray, nanos: Long, screenTurn: Int) {
        var a = v[0]
        var b = v[1]
        var c = v[2]
        var w = if (v.size > 3) v[3] else sqrt(max(0f, 1f - a * a - b * b - c * c))
        val n = sqrt(a * a + b * b + c * c + w * w)
        if (!(n > 0.5f)) return // no usable reading yet (this form also rejects NaN)
        a /= n
        b /= n
        c /= n
        w /= n
        if (!started) {
            started = true
            last = nanos
            setRest(a, b, c, w)
            return
        }
        val ra = rest[0]
        val rb = rest[1]
        val rc = rest[2]
        val rw = rest[3]
        if (a * ra + b * rb + c * rc + w * rw < 0f) { // the same pose has two signs; use the near one
            a = -a
            b = -b
            c = -c
            w = -w
        }
        // Turn since the resting pose, about the phone's own axes: inverse(rest) * now.
        val tx = 2f * (rw * a - ra * w - rb * c + rc * b)
        val ty = 2f * (rw * b - rb * w - rc * a + ra * c)
        // The same, about the screen's axes.
        val sx: Float
        val sy: Float
        when (screenTurn) {
            Surface.ROTATION_90 -> { sx = -ty; sy = tx } // phone turned a quarter anticlockwise
            Surface.ROTATION_180 -> { sx = -tx; sy = -ty }
            Surface.ROTATION_270 -> { sx = ty; sy = -tx }
            else -> { sx = tx; sy = ty }
        }
        x = -tanh(sy / FULL)
        y = tanh(sx / FULL)

        val dt = ((nanos - last) / 1e9f).coerceIn(0f, 0.2f)
        last = nanos
        val far = abs(tx) + abs(ty)
        val k = 1f - exp(-dt / SETTLE * (1f + 4f * max(0f, far - 0.5f))) // quicker after a big move
        setRest(ra + (a - ra) * k, rb + (b - rb) * k, rc + (c - rc) * k, rw + (w - rw) * k)
    }

    private fun setRest(a: Float, b: Float, c: Float, w: Float) {
        val n = sqrt(a * a + b * b + c * c + w * w)
        rest[0] = a / n
        rest[1] = b / n
        rest[2] = c / n
        rest[3] = w / n
    }

    private companion object {
        const val FULL = 0.30f // radians of turn that give a strong lean
        const val SETTLE = 5f  // seconds for a new way of holding it to become level
    }
}
