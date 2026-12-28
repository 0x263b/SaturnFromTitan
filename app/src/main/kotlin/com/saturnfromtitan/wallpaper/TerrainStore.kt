package com.saturnfromtitan.wallpaper

import android.annotation.SuppressLint
import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory

/**
 * Builds mountains in the background for the wallpaper and the control screen together, and keeps
 * the last few on disk. A quick draft is shown first, then the finished version replaces it.
 */
internal class TerrainStore private constructor(private val context: Context) {
    interface Listener {
        /** Called on a background thread. */
        fun onTerrain(picture: TerrainBuilder.Picture) {}

        /** Called on a background or main thread. */
        fun onBusy(busy: Boolean) {}
    }

    private val dir = File(context.filesDir, "terrain").apply { mkdirs() }
    private val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
    private val pool = Executors.newFixedThreadPool(cores, workers)
    private val queue = Executors.newSingleThreadExecutor(workers)
    private val listeners = CopyOnWriteArrayList<Listener>()

    // Guarded by this.
    private var wanted: String? = null
    private var shownKey: String? = null
    private var unsaved: TerrainBuilder.Picture? = null // finished but not yet on disk
    private var latest = 0

    @Volatile
    private var busy = false

    fun add(listener: Listener) {
        listeners.add(listener)
        listener.onBusy(busy)
    }

    fun remove(listener: Listener) {
        listeners.remove(listener)
    }

    @Synchronized
    fun request(shape: TerrainBuilder.Shape) {
        val key = shape.key
        if (key == wanted) return
        val first = wanted == null
        wanted = key
        val id = ++latest
        // At start-up the renderer reads saved mountains itself, so there is nothing to build.
        if (first && isReady(key)) {
            shownKey = key
            return
        }
        setBusy(true)
        queue.execute {
            if (isStale(id)) return@execute
            try {
                make(shape, id)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't finish the mountains", e)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Not enough memory to finish the mountains", e)
            }
            if (!isStale(id)) setBusy(false)
        }
    }

    private fun make(shape: TerrainBuilder.Shape, id: Int) {
        val key = shape.key
        if (isReady(key)) {
            val saved = load(key)
            setShown(key, null)
            show(saved)
            return
        }
        // Drafts always finish, so something keeps changing on screen while a slider is moving.
        TerrainBuilder.build(shape, draft = true, pool, cores) { false }?.let(::show)
        Thread.sleep(300)
        if (isStale(id)) return
        val finished = TerrainBuilder.build(shape, draft = false, pool, cores) { isStale(id) } ?: return
        setShown(key, finished)
        show(finished)
        save(key, finished)
        setShown(key, null)
    }

    /** The best mountains available right now, for a renderer that has none. Null only if storage fails. */
    fun current(): TerrainBuilder.Picture? {
        val key = synchronized(this) {
            unsaved?.let { return it }
            shownKey ?: ORIGINAL
        }
        return try {
            load(key)
        } catch (e: IOException) {
            Log.w(TAG, "Couldn't read saved mountains", e)
            try {
                load(ORIGINAL)
            } catch (e: IOException) {
                null
            }
        }
    }

    @Synchronized
    private fun setShown(key: String, notSavedYet: TerrainBuilder.Picture?) {
        shownKey = key
        unsaved = notSavedYet
    }

    @Synchronized
    private fun isStale(id: Int) = id != latest

    private fun setBusy(value: Boolean) {
        busy = value
        listeners.forEach { it.onBusy(value) }
    }

    private fun show(picture: TerrainBuilder.Picture) = listeners.forEach { it.onTerrain(picture) }

    private fun file(key: String) = File(dir, "$key.bin")

    private fun isReady(key: String) = key == ORIGINAL || file(key).exists()

    private fun load(key: String): TerrainBuilder.Picture {
        if (key == ORIGINAL) return TerrainBuilder.read(context.assets.open("terrain.bin"))
        val file = file(key)
        try {
            val picture = TerrainBuilder.read(file.inputStream().buffered(65536))
            file.setLastModified(System.currentTimeMillis())
            return picture
        } catch (e: IOException) {
            file.delete() // damaged; it will be rebuilt next time
            throw e
        }
    }

    private fun save(key: String, picture: TerrainBuilder.Picture) {
        val part = File(dir, "saving.tmp")
        TerrainBuilder.write(picture, part.outputStream().buffered(65536), level = 1)
        if (!part.renameTo(file(key))) throw IOException("Couldn't save mountains")
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }

    companion object {
        private const val TAG = "TitanWallpaper"
        private const val ORIGINAL = "0-50-50-50-50" // shipped ready-made in assets/terrain.bin
        private const val KEEP = 6

        private val workers = ThreadFactory { job ->
            Thread({
                Process.setThreadPriority(5) // give way to the animation, but stay on the fast cores
                job.run()
            }, "titan-terrain")
        }

        @SuppressLint("StaticFieldLeak") // holds the application context, which lives as long as the process
        private var instance: TerrainStore? = null

        @Synchronized
        fun get(context: Context): TerrainStore =
            instance ?: TerrainStore(context.applicationContext).also { instance = it }
    }
}
