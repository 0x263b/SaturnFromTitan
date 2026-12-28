package com.saturnfromtitan.wallpaper

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** Full-screen live preview with the controls over it. Every change is saved and shown at once. */
class SettingsActivity : Activity(), SurfaceHolder.Callback {
    private class Tab(val button: Button, val page: LinearLayout)
    private class Slider(val bar: SeekBar, val key: String, val lowest: Int)

    private lateinit var scene: SceneThread
    private lateinit var prefs: SharedPreferences
    private lateinit var schemes: List<Prefs.Scheme>
    private lateinit var shapingLabel: TextView
    private lateinit var previousButton: Button

    private val tabs = mutableListOf<Tab>()
    private val sliders = mutableListOf<Slider>()
    private val swatches = mutableListOf<View>()
    private val pastSeeds = mutableListOf<Int>()

    private val terrainListener = object : TerrainStore.Listener {
        override fun onBusy(busy: Boolean) = runOnUiThread {
            shapingLabel.visibility = if (busy) View.VISIBLE else View.INVISIBLE
        }
    }

    // ---- life cycle

    @SuppressLint("ClickableViewAccessibility") // the sliders do everything that dragging does
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs.open(this)
        schemes = Prefs.schemes(assets)
        scene = SceneThread(this)

        val preview = SurfaceView(this)
        preview.holder.addCallback(this)
        preview.setOnTouchListener(TurnByDrag())

        val root = FrameLayout(this)
        root.addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(buildPanel(), panelParams())
        @Suppress("DEPRECATION")
        root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        setContentView(root)
        refresh()
        TerrainStore.get(this).add(terrainListener)
    }

    override fun onResume() {
        super.onResume()
        scene.setVisible(true)
    }

    override fun onPause() {
        scene.setVisible(false)
        super.onPause()
    }

    override fun onDestroy() {
        TerrainStore.get(this).remove(terrainListener)
        scene.stop()
        super.onDestroy()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        scene.setSurface(holder, width, height)

    override fun surfaceDestroyed(holder: SurfaceHolder) = scene.clearSurface()

    // ---- the panel

    private fun panelParams(): FrameLayout.LayoutParams {
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val side = if (wide) Gravity.END else Gravity.CENTER_HORIZONTAL
        return FrameLayout.LayoutParams(if (wide) dp(380) else MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM or side)
    }

    private fun buildPanel(): View {
        val panel = column()
        val r = dp(22).toFloat()
        panel.background = GradientDrawable().apply {
            setColor(PANEL)
            setCornerRadii(floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f))
        }
        panel.isClickable = true // touches on the panel must not turn the planet
        panel.setPadding(dp(20), dp(8), dp(20), dp(16))
        panel.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(
                dp(20), dp(8), dp(20) + insets.systemWindowInsetRight, dp(16) + insets.systemWindowInsetBottom,
            )
            insets
        }

        val controls = buildControls()
        val toggle = textButton(R.string.hide)
        toggle.setOnClickListener {
            val show = controls.visibility != View.VISIBLE
            controls.visibility = if (show) View.VISIBLE else View.GONE
            toggle.setText(if (show) R.string.hide else R.string.show)
        }
        panel.addView(toggle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        panel.addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        panel.addView(buildActions(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        return panel
    }

    private fun buildControls(): View {
        val tabRow = LinearLayout(this)
        val pages = column()

        fun tab(name: Int, weight: Float = 1f, fill: LinearLayout.() -> Unit) {
            val index = tabs.size
            val button = textButton(name).apply {
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                setSingleLine()
                setOnClickListener { selectTab(index) }
            }
            val page = column().apply(fill)
            tabRow.addView(button, LinearLayout.LayoutParams(0, dp(48), weight))
            pages.addView(page)
            tabs += Tab(button, page)
        }

        tab(R.string.tab_color) {
            addView(label(R.string.scheme))
            addView(swatchStrip())
            slider(R.string.tint, Prefs.TINT, -180..180)
        }
        tab(R.string.tab_planet) {
            addView(label(R.string.drag_hint))
            slider(R.string.distance, Prefs.DISTANCE)
            slider(R.string.height, Prefs.HEIGHT)
            slider(R.string.turn, Prefs.TURN, -180..180)
            slider(R.string.tilt, Prefs.TILT, 0..MAX_TILT)
        }
        tab(R.string.tab_mountains, weight = 1.4f) {
            addView(randomizeRow())
            shapingLabel = label(R.string.shaping).apply { visibility = View.INVISIBLE }
            addView(shapingLabel)
            slider(R.string.peaks, Prefs.PEAKS)
            slider(R.string.rugged, Prefs.RUGGED)
            slider(R.string.snow, Prefs.SNOW)
            slider(R.string.ledge, Prefs.LEDGE)
            slider(R.string.lake, Prefs.LAKE)
        }
        tab(R.string.tab_effects) {
            slider(R.string.grain, Prefs.GRAIN)
            slider(R.string.soft, Prefs.SOFT)
            slider(R.string.parallax, Prefs.PARALLAX)
            slider(R.string.lean, Prefs.LEAN)
            slider(R.string.cloud_cover, Prefs.CLOUDS)
            slider(R.string.cloud_speed, Prefs.SPEED)
        }
        selectTab(0)

        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Leave the planet visible above the controls.
                val tallest = (resources.displayMetrics.heightPixels * 0.40f).roundToInt()
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(tallest, MeasureSpec.AT_MOST))
            }
        }
        scroll.isScrollbarFadingEnabled = false
        scroll.addView(pages)

        return column().apply {
            addView(tabRow)
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private fun selectTab(index: Int) = tabs.forEachIndexed { i, tab ->
        val chosen = i == index
        tab.page.visibility = if (chosen) View.VISIBLE else View.GONE
        tab.button.setTextColor(if (chosen) GOLD else GRAY)
        tab.button.isSelected = chosen
    }

    private fun buildActions(): View {
        val reset = textButton(R.string.reset)
        reset.setOnClickListener {
            save(Prefs.defaults)
            refresh()
        }
        val set = textButton(R.string.set_wallpaper).apply {
            background = pill(GOLD)
            setTextColor(INK)
            setOnClickListener { openPicker() }
        }
        return LinearLayout(this).apply {
            addView(reset, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(set, LinearLayout.LayoutParams(0, dp(48), 2f))
        }
    }

    private fun randomizeRow(): View {
        fun updatePrevious() {
            previousButton.isEnabled = pastSeeds.isNotEmpty()
            previousButton.alpha = if (pastSeeds.isEmpty()) 0.4f else 1f
        }

        val random = textButton(R.string.randomize).apply {
            background = pill(GOLD_TINT).apply { setStroke(dp(1), GOLD) }
            setOnClickListener {
                pastSeeds += Prefs.get(prefs, Prefs.SEED)
                save(mapOf(Prefs.SEED to Random.nextInt(1, 1_000_001)))
                updatePrevious()
            }
        }
        previousButton = textButton(R.string.previous)
        previousButton.setOnClickListener {
            if (pastSeeds.isEmpty()) return@setOnClickListener
            save(mapOf(Prefs.SEED to pastSeeds.removeAt(pastSeeds.lastIndex)))
            updatePrevious()
        }
        updatePrevious()

        return LinearLayout(this).apply {
            setPadding(0, dp(6), 0, 0)
            addView(random, LinearLayout.LayoutParams(0, dp(48), 2f))
            addView(previousButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
    }

    private fun swatchStrip(): View {
        val row = LinearLayout(this)
        schemes.forEachIndexed { index, scheme ->
            val swatch = TextView(this).apply {
                text = scheme.name
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER
                setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), Color.BLACK)
                isFocusable = true
                setOnClickListener {
                    save(mapOf(Prefs.SCHEME to index))
                    refresh()
                }
            }
            swatches += swatch
            row.addView(swatch, LinearLayout.LayoutParams(dp(104), dp(56)).apply { setMargins(0, dp(6), dp(10), dp(6)) })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun LinearLayout.slider(name: Int, key: String, range: IntRange = 0..100) {
        val bar = SeekBar(context).apply {
            max = range.last - range.first
            contentDescription = getString(name)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                save(mapOf(key to value + range.first))
                if (key == Prefs.PARALLAX) scene.sway()
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        sliders += Slider(bar, key, range.first)
        addView(label(name))
        addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    // ---- behavior

    /** Sideways drags rotate the planet; up-and-down drags open and close the rings. */
    private inner class TurnByDrag : View.OnTouchListener {
        private var startX = 0f
        private var startY = 0f
        private var turn = 0
        private var tilt = 0

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    turn = Prefs.get(prefs, Prefs.TURN)
                    tilt = Prefs.get(prefs, Prefs.TILT)
                }
                MotionEvent.ACTION_MOVE -> {
                    val unit = min(view.width, view.height).toFloat()
                    val newTurn = turn + ((event.x - startX) / unit * 180f).roundToInt()
                    val newTilt = tilt + ((event.y - startY) / unit * 90f).roundToInt()
                    save(
                        mapOf(
                            Prefs.TURN to (newTurn + 180).mod(360) - 180, // wrap to -180..179
                            Prefs.TILT to newTilt.coerceIn(0, MAX_TILT),
                        ),
                    )
                    syncSliders()
                }
            }
            return true
        }
    }

    private fun save(values: Map<String, Int>) {
        val edit = prefs.edit()
        for ((key, value) in values) edit.putInt(key, value)
        edit.apply()
    }

    /** Makes every control match what is saved. */
    private fun refresh() {
        val chosen = Prefs.get(prefs, Prefs.SCHEME)
        swatches.forEachIndexed { i, swatch ->
            val sky = schemes[i].argb.copyOf(3)
            swatch.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, sky).apply {
                setCornerRadius(dp(14).toFloat())
                if (i == chosen) setStroke(dp(3), Color.WHITE)
            }
            swatch.isSelected = i == chosen
        }
        syncSliders()
    }

    private fun syncSliders() = sliders.forEach { it.bar.progress = Prefs.get(prefs, it.key) - it.lowest }

    private fun openPicker() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, TitanWallpaper::class.java),
        )
        if (!open(direct) && !open(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) {
            Toast.makeText(this, R.string.unsupported, Toast.LENGTH_LONG).show()
        }
    }

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    // ---- small view helpers

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun label(words: Int) = TextView(this).apply {
        setText(words)
        setTextColor(PALE)
        textSize = 14f
        setPadding(0, dp(8), 0, 0)
    }

    private fun textButton(words: Int) = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        setText(words)
        setAllCaps(false)
        setTextColor(GOLD)
        textSize = 15f
    }

    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        setCornerRadius(dp(24).toFloat())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val MAX_TILT = 80

        const val GOLD = 0xFFE8C48A.toInt()
        const val GOLD_TINT = 0x26E8C48A
        const val GRAY = 0xFF98A2B0.toInt()
        const val PALE = 0xFFD5DCE6.toInt()
        const val INK = 0xFF1B1408.toInt()
        const val PANEL = 0xD90C1017.toInt()
    }
}
