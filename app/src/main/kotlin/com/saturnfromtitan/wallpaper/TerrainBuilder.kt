package com.saturnfromtitan.wallpaper

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Runs Terrain across several cores, and reads and writes finished terrain. */
internal object TerrainBuilder {
    /** Everything that needs a rebuild when it changes. Sliders run 0..100. */
    class Shape(val seed: Int, height: Int, rugged: Int, near: Int, lake: Int) {
        val key = "$seed-$height-$rugged-$near-$lake"
        val p = floatArrayOf(height / 100f, rugged / 100f, near / 100f, lake / 100f) // see Terrain.scale
    }

    /** Three layers of packed pixels: far range, main mountains, near ledge. See Terrain for the channels. */
    class Picture(val width: Int, val height: Int) {
        val layers = Array(3) { IntArray(width * height) }
    }

    /** Returns null if stopped early. Draft is roughly ten times faster than the final. */
    fun build(shape: Shape, draft: Boolean, pool: ExecutorService, cores: Int, stopped: () -> Boolean): Picture? {
        val seed = shape.seed
        val coarseWide = if (draft) 768 else 1536
        val fineWide = if (draft) 1024 else 3072

        // Entries are dropped as soon as they are used, to keep memory low.
        val coarse = arrayOfNulls<FloatArray>(3)
        for (layer in 0..2) {
            val rows = Terrain.rows(layer, coarseWide)
            val grid = FloatArray(coarseWide * rows)
            coarse[layer] = grid
            val marks = if (layer == 2) Terrain.ledge(seed) else Terrain.peaks(layer, seed)
            pool.spread(cores, rows) { from, to ->
                Terrain.base(grid, coarseWide, rows, layer, seed, shape.p, marks, from, to)
            }
            if (stopped()) return null
        }

        // Rain can't be split up, but the three layers can rain at once.
        pool.spread(3, 3) { from, to ->
            for (layer in from until to) {
                val rows = Terrain.rows(layer, coarseWide)
                val near = layer == 2
                Terrain.erode(
                    coarse[layer]!!, coarseWide, rows,
                    coarseWide * rows / (if (near) 4 else 2), if (near) 0.55f else 0.9f,
                )
            }
        }

        val picture = if (draft) Picture(1024, 704) else Picture(2048, 1408)
        for (layer in 0..2) {
            if (stopped()) return null
            val coarseRows = Terrain.rows(layer, coarseWide)
            val fineRows = Terrain.rows(layer, fineWide)
            val rough = coarse[layer]!!
            coarse[layer] = null
            val ground = FloatArray(fineWide * fineRows)
            pool.spread(cores, fineRows) { from, to ->
                Terrain.detail(ground, fineWide, fineRows, rough, coarseWide, coarseRows, layer, seed, shape.p, from, to)
            }
            if (stopped()) return null

            val cell = 2f * Terrain.halfX(layer) / fineWide
            val shade = FloatArray(fineWide * fineRows)
            Terrain.shadow(shade, ground, fineWide, fineRows, cell)

            val qx = fineWide / 4
            val qz = fineRows / 4
            val small = FloatArray(qx * qz)
            val blurred = FloatArray(qx * qz)
            val veryBlurred = FloatArray(qx * qz)
            Terrain.shrink(small, qx, qz, ground, fineWide)
            val radius = when (layer) { 0 -> 0.13f; 1 -> 0.075f; else -> 0.026f } / (cell * 4f)
            Terrain.blur(blurred, small, qx, qz, max(1, radius.roundToInt()))
            Terrain.blur(veryBlurred, small, qx, qz, max(2, (radius * 4.8f).roundToInt()))

            pool.spread(cores, picture.width) { from, to ->
                Terrain.render(
                    picture.layers[layer], picture.width, picture.height, if (draft) 1 else 2,
                    ground, shade, fineWide, fineRows, blurred, veryBlurred, qx, qz, layer, seed, from, to,
                )
            }
        }
        return picture
    }

    /** Splits 0 until [count] into chunks, runs [work] on each, and waits for them all. */
    private fun ExecutorService.spread(cores: Int, count: Int, work: (from: Int, to: Int) -> Unit) {
        val chunks = min(count, if (cores <= 3) cores else cores * 4)
        fun edge(chunk: Int) = (count.toLong() * chunk / chunks).toInt()
        val jobs = List(chunks) { chunk -> Callable { work(edge(chunk), edge(chunk + 1)) } }
        try {
            invokeAll(jobs).forEach { it.get() }
        } catch (e: ExecutionException) {
            throw IllegalStateException(e.cause)
        }
    }

    // File format: width, height, then per layer and channel the differences between neighbors, deflated.

    fun write(picture: Picture, to: OutputStream, level: Int) {
        val deflater = Deflater(level)
        try {
            DataOutputStream(DeflaterOutputStream(to, deflater, 65536)).use { out ->
                out.writeInt(picture.width)
                out.writeInt(picture.height)
                val row = ByteArray(picture.width)
                for (pixels in picture.layers) for (shift in 0..24 step 8) for (y in 0 until picture.height) {
                    val start = y * picture.width
                    var previous = 0
                    for (x in row.indices) {
                        val value = (pixels[start + x] ushr shift) and 255
                        row[x] = (value - previous).toByte()
                        previous = value
                    }
                    out.write(row)
                }
            }
        } finally {
            deflater.end()
        }
    }

    fun read(from: InputStream): Picture = DataInputStream(InflaterInputStream(from)).use { input ->
        val width = input.readInt()
        val height = input.readInt()
        if (width !in 1..4096 || height !in 1..4096) throw IOException("Bad size")
        val picture = Picture(width, height)
        val row = ByteArray(width)
        for (pixels in picture.layers) for (shift in 0..24 step 8) for (y in 0 until height) {
            input.readFully(row)
            val start = y * width
            var value = 0
            for (x in row.indices) {
                value = (value + row[x]) and 255
                pixels[start + x] = pixels[start + x] or (value shl shift)
            }
        }
        picture
    }
}
