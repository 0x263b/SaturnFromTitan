package com.saturnfromtitan.wallpaper

import android.annotation.TargetApi
import android.app.WallpaperColors
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder

class TitanWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = TitanEngine()

    private inner class TitanEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val pages = PageTracker()
        private val prefs = Prefs.open(this@TitanWallpaper)
        private lateinit var scene: SceneThread
        private var width = 0f

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            scene = SceneThread(this@TitanWallpaper)
            setOffsetNotificationsEnabled(true)
            setTouchEventsEnabled(true) // only watched, never taken from the launcher
            prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
            super.onSurfaceChanged(holder, format, w, h)
            width = w.toFloat()
            scene.setSurface(holder, w, h)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            scene.clearSurface()
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) = scene.setVisible(visible)

        override fun onOffsetsChanged(x: Float, y: Float, xStep: Float, yStep: Float, xPixels: Int, yPixels: Int) =
            scene.setOffset(pages.onOffsets(x, xStep))

        override fun onTouchEvent(event: MotionEvent) {
            when (val action = event.actionMasked) {
                MotionEvent.ACTION_DOWN -> pages.onDown(event.x, event.y, event.eventTime)
                MotionEvent.ACTION_MOVE -> scene.setOffset(pages.onMove(event.x, event.y, width))
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> scene.setOffset(
                    pages.onUp(event.x, width, event.eventTime, cancelled = action == MotionEvent.ACTION_CANCEL),
                )
            }
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
            if (Build.VERSION.SDK_INT >= 27 && key == Prefs.SCHEME) notifyColorsChanged()
        }

        /** Lets system theming follow the chosen color scheme. Only Android 8.1 and later call this. */
        @TargetApi(27)
        override fun onComputeColors(): WallpaperColors? {
            val colors = Prefs.scheme(Prefs.schemes(assets), prefs).argb
            return WallpaperColors(Color.valueOf(colors[1]), Color.valueOf(colors[2]), Color.valueOf(colors[7]))
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            scene.stop()
            super.onDestroy()
        }
    }
}
