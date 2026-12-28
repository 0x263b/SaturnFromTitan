package com.saturnfromtitan.wallpaper

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

/**
 * Works out which home-screen page is showing, from -1 (first) to 1 (last).
 * Most launchers report this. Some stay silent, so until one speaks up the swipes themselves are
 * followed instead: each swipe moves one step along a row of five imagined pages.
 */
internal class PageTracker {
    private var lastX = Float.NaN
    private var launcherReports = false

    private var position = 0f
    private var settled = 0f

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var down = false
    private var sideways = false
    private var rejected = false

    /** From WallpaperService.Engine.onOffsetsChanged. Returns the new position. */
    fun onOffsets(x: Float, step: Float): Float {
        if (!lastX.isNaN() && abs(x - lastX) > 0.001f) launcherReports = true
        lastX = x
        // A step of 0 or 1 can mean a single page, which should sit in the middle, or two pages.
        // Movement tells them apart.
        if (launcherReports || (step > 0f && step < 1f)) {
            position = onScale(x * 2f - 1f)
            settled = position
        }
        return position
    }

    fun onDown(x: Float, y: Float, time: Long) {
        down = true
        sideways = false
        rejected = false
        downX = x
        downY = y
        downTime = time
    }

    fun onMove(x: Float, y: Float, width: Float): Float {
        if (!down || rejected || launcherReports || width <= 0f) return position
        val dx = x - downX
        val dy = y - downY
        val slop = width * 0.025f
        if (!sideways) {
            if (abs(dy) > slop && abs(dy) >= abs(dx)) rejected = true // app drawer or notifications
            else if (abs(dx) > slop) sideways = true
        }
        if (sideways) position = onScale(settled - dx / width * STEP)
        return position
    }

    fun onUp(x: Float, width: Float, time: Long, cancelled: Boolean): Float {
        if (down && sideways && !launcherReports && width > 0f) {
            val pages = (x - downX) / width
            val speed = pages / max(1f, (time - downTime).toFloat()) * 1000f // pages per second
            val turned = abs(pages) > 0.4f || (abs(speed) > 0.5f && abs(pages) > 0.05f)
            if (!cancelled && turned) settled = onScale(settled - sign(pages) * STEP)
            position = settled
        }
        down = false
        sideways = false
        return position
    }

    private fun onScale(v: Float) = v.coerceIn(-1f, 1f)

    private companion object {
        const val STEP = 0.5f
    }
}
