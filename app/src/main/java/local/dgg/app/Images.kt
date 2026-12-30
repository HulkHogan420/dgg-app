package local.dgg.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.Executors

// Pictures from the web: loading and keeping them, moving ones, and the lists of emotes and badges.

/** Small web helper for public files. Call from a background thread. */
fun download(url: String, limit: Int = Int.MAX_VALUE, name: String? = null): ByteArray {
    val connection = URL(url).openConnection() as HttpURLConnection
    if (name != null) connection.setRequestProperty("User-Agent", name)
    connection.connectTimeout = 15_000
    connection.readTimeout = 15_000
    try {
        if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
        if (limit == Int.MAX_VALUE) return connection.inputStream.use { it.readBytes() }
        val bytes = java.io.ByteArrayOutputStream()
        val part = ByteArray(16_384)
        connection.inputStream.use {
            var got = it.read(part)
            while (got >= 0) {
                bytes.write(part, 0, got)
                if (bytes.size() > limit) error("Too big")
                got = it.read(part)
            }
        }
        return bytes.toByteArray()
    } finally {
        connection.disconnect()
    }
}

/** The pictures of an animated PNG, put together, and when each one ends. */
class Movie(val frames: List<Bitmap>, val ends: LongArray)

/** A picture that may still be loading. [tick] changes when an animated one has a new frame. */
class Picture {
    var drawable by mutableStateOf<Drawable?>(null)
    var movie: Movie? = null
    var tick by mutableIntStateOf(0)

    /** How many places on screen show it. */
    var users = 0
}

/** Downloads pictures. Emotes and badges are kept, on the phone too. Stream pictures change, so only recent ones are. */
object Images {
    private const val FRESH = 5 * 60 * 1000L
    private val kept = HashMap<String, Picture>()

    private class Recent(val picture: Picture, var loadedAt: Long)

    private val recent = object : LinkedHashMap<String, Recent>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Recent>) = size > 60
    }
    private val workers = Executors.newFixedThreadPool(4)

    /** Addresses of emotes this phone can't open. Their names are shown instead. */
    val broken = mutableStateMapOf<String, Boolean>()

    /** Call on the main thread. */
    fun get(context: Context, url: String, keep: Boolean): Picture {
        if (keep) return kept.getOrPut(url) { Picture().also { fetchKept(context, url, it) } }
        val now = SystemClock.elapsedRealtime()
        val entry = recent.getOrPut(url) { Recent(Picture(), -FRESH) }
        if (now - entry.loadedAt >= FRESH) {
            entry.loadedAt = now
            // The old picture stays until the new one is here.
            fetch(context, url, false, entry.picture) { entry.loadedAt = -FRESH }
        }
        return entry.picture
    }

    private fun fetchKept(context: Context, url: String, picture: Picture) {
        fetch(context, url, true, picture) {
            // Tried again by itself while it is on screen, otherwise the next time it is needed.
            if (picture.users > 0 && url !in broken) mainHandler.postDelayed({ fetchKept(context, url, picture) }, 10_000) else kept.remove(url)
        }
    }

    private fun fetch(context: Context, url: String, keep: Boolean, picture: Picture, failed: () -> Unit) {
        val folder = File(context.applicationContext.cacheDir, "pictures")
        workers.execute {
            val bytes = try {
                load(folder, url, keep)
            } catch (e: Exception) {
                mainHandler.post(failed)
                return@execute
            }
            try {
                val movie = if (keep) movie(bytes) else null
                val drawable = movie?.let { BitmapDrawable(context.resources, it.frames[0]) } ?: decode(bytes)
                mainHandler.post { show(picture, drawable, movie) }
            } catch (e: Exception) {
                // Maybe it was only saved badly, so it is fetched again next time the app opens.
                if (keep) file(folder, url).delete()
                mainHandler.post {
                    if (keep) broken[url] = true
                    failed()
                }
            }
        }
    }

    private fun file(folder: File, url: String) = File(folder, url.substringAfterLast('/').filter { it.isLetterOrDigit() || it in ".-_" })

    private fun load(folder: File, url: String, keep: Boolean): ByteArray {
        val file = file(folder, url)
        if (keep && file.exists()) return file.readBytes()
        val bytes = download(url)
        if (keep) {
            folder.mkdirs()
            val part = File(folder, "${file.name}.${System.nanoTime()}")
            part.writeBytes(bytes)
            part.renameTo(file)
        }
        return bytes
    }

    private fun decode(bytes: ByteArray): Drawable =
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes)))

    private fun movie(bytes: ByteArray): Movie? {
        val file = Apng.read(bytes) ?: return null
        var now = Bitmap.createBitmap(file.width, file.height, Bitmap.Config.ARGB_8888)
        val frames = ArrayList<Bitmap>()
        val ends = LongArray(file.parts.size)
        var time = 0L
        file.parts.forEachIndexed { i, part ->
            // If one part is damaged, show the ordinary picture.
            val piece = BitmapFactory.decodeByteArray(part.png, 0, part.png.size) ?: return null
            val before = if (part.after == Apng.UNDO) now.copy(Bitmap.Config.ARGB_8888, true) else null
            val canvas = android.graphics.Canvas(now)
            fun clear() = canvas.withSave {
                clipRect(part.x, part.y, part.x + part.width, part.y + part.height)
                drawColor(0, PorterDuff.Mode.CLEAR)
            }
            if (!part.over) clear()
            canvas.drawBitmap(piece, null, Rect(part.x, part.y, part.x + part.width, part.y + part.height), null)
            frames += now.copy(Bitmap.Config.ARGB_8888, false)
            if (part.after == Apng.CLEAR) clear() else if (before != null) now = before
            time += part.millis
            ends[i] = time
        }
        return Movie(frames, ends)
    }

    private inline fun android.graphics.Canvas.withSave(draw: android.graphics.Canvas.() -> Unit) {
        val saved = save()
        draw()
        restoreToCount(saved)
    }

    private fun show(picture: Picture, drawable: Drawable, movie: Movie?) {
        if (drawable is AnimatedImageDrawable) {
            drawable.callback = object : Drawable.Callback {
                override fun invalidateDrawable(who: Drawable) {
                    picture.tick++
                }

                override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) {
                    mainHandler.postAtTime(what, who, time)
                }

                override fun unscheduleDrawable(who: Drawable, what: Runnable) = mainHandler.removeCallbacks(what, who)
            }
        }
        picture.movie = movie
        picture.drawable = drawable
    }
}

/** If it is a [strip], the picture has several frames side by side. Sizes are in site pixels. */
class Emote(
    val name: String,
    val url: String,
    val width: Int,
    val height: Int,
    val strip: Boolean,
    val frames: Int,
    val frameMillis: Long,
    /** The frame it stops on. */
    val rest: Int,
    val tier: Int,
    val patreon: Boolean,
)

class Flair(val name: String, val label: String, val url: String, val width: Int, val height: Int, val hidden: Boolean, val color: Int?, val rainbow: Boolean = false)

/** The site's current emotes and badges. Both lists come from the site, so new ones just appear. */
class Assets(private val context: Context) {
    var emotes by mutableStateOf<Map<String, Emote>>(emptyMap())
        private set

    /** Most important first. */
    var flairs by mutableStateOf<List<Flair>>(emptyList())
        private set
    private val worker = Executors.newSingleThreadExecutor()

    /** The site gives subscribers of each tier a badge with a colour. */
    fun tierColor(tier: Int): Int? = tierFlairs[tier]?.let { name -> flairs.firstOrNull { it.name == name }?.color }

    fun load() = worker.execute {
        // The lists from last time are there at once, so nothing has to wait for the connection.
        if (shown == null) runCatching { read { File(context.filesDir, it).readBytes() } }
        val fresh = "?_=${System.currentTimeMillis()}"
        try {
            read { name -> text(name, (if (name == "flairs.json") Links.FLAIRS else Links.EMOTES) + "." + name.substringAfter('.') + fresh) }
        } catch (e: Exception) {
            EventLog.add("Emotes failed to load: ${e.message}")
            mainHandler.postDelayed(::load, 30_000)
        }
    }

    /** The lists that are in use, as they came. Only for the worker. */
    private var shown: List<String>? = null

    /** Puts the lists to use that [get] gives for their names. If they are still the same there is nothing to do. */
    private fun read(get: (String) -> ByteArray) {
        val lists = listOf("emotes.css", "emotes.json", "flairs.json").map { String(get(it)) }
        if (lists == shown) return
        val emotes = parseEmotes(JSONArray(lists[1]), lists[0])
        val flairs = parseFlairs(JSONArray(lists[2]))
        shown = lists
        mainHandler.post {
            this.emotes = emotes
            this.flairs = flairs
            EventLog.add("${emotes.size} emotes and ${flairs.size} badges loaded")
        }
    }

    /** The newest list, or the last good one if the connection fails. */
    private fun text(name: String, url: String): ByteArray {
        val saved = File(context.filesDir, name)
        return try {
            download(url).also {
                // In one step, so that a list can't end up half written.
                val part = File(context.filesDir, "$name.part")
                part.writeBytes(it)
                part.renameTo(saved)
            }
        } catch (e: Exception) {
            if (saved.exists()) saved.readBytes() else throw e
        }
    }

    private fun parseEmotes(list: JSONArray, css: String): Map<String, Emote> {
        val rules = EmoteShape.rules(css)
        val result = LinkedHashMap<String, Emote>()
        eachOf(list) { json ->
            val image = json.getJSONArray("image").getJSONObject(0)
            val name = json.getString("prefix")
            val height = image.getInt("height")
            val rule = rules[name].orEmpty()
            val shape = EmoteShape.of(rule, image.getInt("width"), height)
            val shown = EmoteShape.height(rule, height)
            val width = if (shown == height) shape.width else (shape.width * shown / height).coerceAtLeast(1)
            result[name] = Emote(
                name, image.getString("url"), width, shown, shape.strip, shape.frames, shape.frameMillis, shape.rest,
                json.optInt("minimumSubTier"), json.optBoolean("patreonOnly"),
            )
        }
        return result
    }

    private fun parseFlairs(list: JSONArray): List<Flair> {
        val result = ArrayList<Pair<Int, Flair>>()
        eachOf(list) { json ->
            // Some badges are only a name colour and have no picture.
            val image = json.optJSONArray("image")?.optJSONObject(0)?.takeIf { it.optInt("width") > 0 && !it.isNull("url") }
            result += json.optInt("priority") to Flair(
                // Without any label, showing the badge in a message would crash.
                json.getString("name"), json.optString("label").ifBlank { "Badge" }, image?.getString("url").orEmpty(),
                image?.getInt("width") ?: 0, image?.getInt("height") ?: 0, image == null || json.optBoolean("hidden"),
                runCatching { android.graphics.Color.parseColor(json.optString("color")) }.getOrNull(),
                json.optBoolean("rainbowColor"),
            )
        }
        return result.sortedBy { it.first }.map { it.second }
    }

    /** One entry the app can't read is skipped, so it can't take the rest of the list with it. */
    private fun eachOf(list: JSONArray, use: (JSONObject) -> Unit) {
        var skipped = 0
        for (i in 0 until list.length()) {
            try {
                use(list.getJSONObject(i))
            } catch (e: Exception) {
                skipped++
            }
        }
        if (skipped > 0) EventLog.add("Skipped $skipped entries the app can't read")
    }
}

private val tierFlairs = mapOf(1 to "flair13", 2 to "flair1", 3 to "flair3", 4 to "flair8", 5 to "flair42")

private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

/**
 * Plays for a moment, like the site, then rests. It starts over each time [again] changes, and never
 * stops while [always] is on.
 */
@Composable
fun EmoteImage(picture: Picture, emote: Emote, modifier: Modifier, animate: Boolean, again: Int, always: Boolean) {
    val drawable = picture.drawable
    val movie = picture.movie?.takeIf { !emote.strip }
    var frame by remember(emote, movie) { mutableIntStateOf(if (movie != null) 0 else emote.rest) }
    DisposableEffect(picture) {
        picture.users++
        onDispose {
            // Nothing should keep playing where no one can see it.
            if (--picture.users == 0) (picture.drawable as? AnimatedImageDrawable)?.stop()
        }
    }
    if (animate && drawable != null) {
        LaunchedEffect(drawable, again, always) {
            if (drawable is AnimatedImageDrawable) {
                drawable.repeatCount = if (always) AnimatedImageDrawable.REPEAT_INFINITE else 4
                if (again > 0) drawable.stop()
                if (!drawable.isRunning) drawable.start()
                return@LaunchedEffect
            }
            val count = movie?.frames?.size ?: emote.frames
            if (count < 2) return@LaunchedEffect
            val round = movie?.ends?.last() ?: (emote.frames * emote.frameMillis)
            // Short ones play a few times, long ones once. Some animated PNGs last only a blink.
            val rounds = if (movie != null) (4000 / round).coerceAtLeast(1) else (6000 / round).coerceIn(1, 4)
            // Waiting for the screen also means it stands still while the app is out of sight.
            val begin = withFrameMillis { it }
            while (true) {
                val age = withFrameMillis { it } - begin
                if (!always && age >= round * rounds) break
                val now = age % round
                frame = movie?.ends?.indexOfFirst { it > now } ?: (now / emote.frameMillis).toInt().coerceAtMost(count - 1)
                val end = movie?.ends?.get(frame) ?: ((frame + 1) * emote.frameMillis)
                // A little early, as the wait for the next screen refresh comes on top.
                delay((end - now - 8).coerceAtLeast(1))
            }
            frame = if (movie != null) 0 else emote.rest
        }
    }
    Canvas(modifier) {
        val target = Rect(0, 0, size.width.toInt(), size.height.toInt())
        if (movie != null) {
            drawIntoCanvas { it.nativeCanvas.drawBitmap(movie.frames[frame.coerceIn(movie.frames.indices)], null, target, smooth) }
        } else if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            val one = if (emote.strip) (emote.width * bitmap.height / emote.height).coerceIn(1, bitmap.width) else bitmap.width
            val left = (frame * one).coerceAtMost(bitmap.width - one)
            drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, Rect(left, 0, left + one, bitmap.height), target, smooth) }
        } else if (drawable != null) {
            picture.tick
            drawable.bounds = target
            drawIntoCanvas { drawable.draw(it.nativeCanvas) }
        }
    }
}

/** A plain picture, cropped to fill its box. */
@Composable
fun WebImage(picture: Picture, modifier: Modifier) {
    Canvas(modifier) {
        val drawable = picture.drawable ?: return@Canvas
        if (drawable !is BitmapDrawable) {
            // A moving picture. Its first frame is enough here.
            drawable.bounds = Rect(0, 0, size.width.toInt(), size.height.toInt())
            return@Canvas drawIntoCanvas { drawable.draw(it.nativeCanvas) }
        }
        val bitmap = drawable.bitmap
        val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
        val w = (size.width / scale).toInt()
        val h = (size.height / scale).toInt()
        val x = (bitmap.width - w) / 2
        val y = (bitmap.height - h) / 2
        val target = Rect(0, 0, size.width.toInt(), size.height.toInt())
        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, Rect(x, y, x + w, y + h), target, smooth) }
    }
}
