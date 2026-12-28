package com.saturnfromtitan.wallpaper

import android.content.Context
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.Color
import org.json.JSONObject

/** The saved controls, plus the color schemes from assets/schemes.json. */
internal object Prefs {
    const val SCHEME = "scheme"
    const val TINT = "tint"

    const val DISTANCE = "distance"
    const val HEIGHT = "height"
    const val TURN = "turn"
    const val TILT = "tilt"

    const val SEED = "seed"
    const val PEAKS = "peaks"
    const val RUGGED = "rugged"
    const val LEDGE = "ledge"
    const val LAKE = "lake"
    const val SNOW = "snow"

    const val GRAIN = "grain"
    const val SOFT = "soft"
    const val PARALLAX = "parallax"
    const val LEAN = "lean"
    const val CLOUDS = "clouds"
    const val SPEED = "speed"

    /** Every control and its starting value. */
    val defaults: Map<String, Int> = mapOf(
        SCHEME to 0, TINT to 0,
        DISTANCE to 55, HEIGHT to 50, TURN to 22, TILT to 18,
        SEED to 0, PEAKS to 50, RUGGED to 50, LEDGE to 50, LAKE to 50, SNOW to 50,
        GRAIN to 50, SOFT to 50, PARALLAX to 50, LEAN to 50, CLOUDS to 50, SPEED to 50,
    )

    fun open(context: Context): SharedPreferences =
        context.getSharedPreferences("scene", Context.MODE_PRIVATE)

    fun get(prefs: SharedPreferences, key: String): Int = prefs.getInt(key, defaults.getValue(key))

    fun shape(prefs: SharedPreferences) = TerrainBuilder.Shape(
        seed = get(prefs, SEED),
        height = get(prefs, PEAKS),
        rugged = get(prefs, RUGGED),
        near = get(prefs, LEDGE),
        lake = get(prefs, LAKE),
    )

    class Scheme(
        val name: String,
        /** 0 = golden Saturn, 1 = nearly white. */
        val planetWhite: Float,
        /** Eight colors in the order the shader expects; see "order" in schemes.json. */
        val argb: IntArray,
    ) {
        /** The same colors as red, green, blue triples, 0..1. */
        val rgb = FloatArray(argb.size * 3) { i ->
            val c = argb[i / 3]
            when (i % 3) {
                0 -> Color.red(c)
                1 -> Color.green(c)
                else -> Color.blue(c)
            } / 255f
        }
    }

    fun schemes(assets: AssetManager): List<Scheme> {
        val list = JSONObject(assets.open("schemes.json").use { it.readBytes() }.decodeToString())
            .getJSONArray("schemes")
        return List(list.length()) { i ->
            val scheme = list.getJSONObject(i)
            val colors = scheme.getJSONArray("colors")
            Scheme(
                name = scheme.getString("name"),
                planetWhite = scheme.optDouble("planetWhite", 0.0).toFloat(),
                argb = IntArray(8) { Color.parseColor(colors.getString(it)) },
            )
        }
    }

    /** The chosen scheme, or the nearest valid one. */
    fun scheme(all: List<Scheme>, prefs: SharedPreferences) = all[get(prefs, SCHEME).coerceIn(all.indices)]
}
