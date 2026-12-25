package local.dgg.app

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import kotlin.math.roundToInt

/** Small web helper for public files. Call from a background thread. */
fun download(url: String): ByteArray {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 15_000
    connection.readTimeout = 15_000
    try {
        if (connection.responseCode != 200) error("HTTP ${connection.responseCode}")
        return connection.inputStream.use { it.readBytes() }
    } finally {
        connection.disconnect()
    }
}

/** A picture that may still be loading. [tick] changes when an animated one has a new frame. */
class Picture {
    var drawable by mutableStateOf<Drawable?>(null)
    var tick by mutableIntStateOf(0)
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

    /** Call on the main thread. */
    fun get(context: Context, url: String, keep: Boolean): Picture {
        // If it fails, forget it, so it is tried again the next time it is needed.
        if (keep) return kept.getOrPut(url) { Picture().also { fetch(context, url, true, it) { kept.remove(url) } } }
        val now = SystemClock.elapsedRealtime()
        val entry = recent.getOrPut(url) { Recent(Picture(), -FRESH) }
        if (now - entry.loadedAt >= FRESH) {
            entry.loadedAt = now
            // The old picture stays until the new one is here.
            fetch(context, url, false, entry.picture) { entry.loadedAt = -FRESH }
        }
        return entry.picture
    }

    private fun fetch(context: Context, url: String, keep: Boolean, picture: Picture, failed: () -> Unit) {
        val folder = File(context.applicationContext.cacheDir, "pictures")
        workers.execute {
            val drawable = try {
                decode(load(folder, url, keep))
            } catch (e: Exception) {
                mainHandler.post(failed)
                return@execute
            }
            mainHandler.post { show(picture, drawable) }
        }
    }

    private fun load(folder: File, url: String, keep: Boolean): ByteArray {
        val file = File(folder, url.substringAfterLast('/').filter { it.isLetterOrDigit() || it in ".-_" })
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

    private fun show(picture: Picture, drawable: Drawable) {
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
            // A few rounds, like the site. It starts again when the emote is next used.
            drawable.repeatCount = 4
            drawable.start()
        }
        picture.drawable = drawable
    }
}

/** [frames] above 1 means the picture is a strip of frames side by side. Sizes are in site pixels. */
class Emote(
    val name: String,
    val url: String,
    val width: Int,
    val height: Int,
    val frames: Int,
    val frameMillis: Long,
    /** The frame it stops on. */
    val rest: Int,
    val tier: Int,
    val patreon: Boolean,
)

class Flair(val name: String, val label: String, val url: String, val width: Int, val height: Int, val hidden: Boolean, val color: Int?)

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
        val fresh = "?_=${System.currentTimeMillis()}"
        try {
            val css = String(text("emotes.css", Links.EMOTES + ".css" + fresh))
            val emotes = parseEmotes(JSONArray(String(text("emotes.json", Links.EMOTES + ".json" + fresh))), css)
            val flairs = parseFlairs(JSONArray(String(text("flairs.json", Links.FLAIRS + ".json" + fresh))))
            mainHandler.post {
                this.emotes = emotes
                this.flairs = flairs
                EventLog.add("${emotes.size} emotes and ${flairs.size} badges loaded")
            }
        } catch (e: Exception) {
            EventLog.add("Emotes failed to load: ${e.message}")
            mainHandler.postDelayed(::load, 30_000)
        }
    }

    /** The newest list, or the last good one if the connection fails. */
    private fun text(name: String, url: String): ByteArray {
        val saved = File(context.filesDir, name)
        return try {
            download(url).also(saved::writeBytes)
        } catch (e: Exception) {
            if (saved.exists()) saved.readBytes() else throw e
        }
    }

    private fun parseEmotes(list: JSONArray, css: String): Map<String, Emote> {
        val rules = HashMap<String, String>()
        // Only the resting look counts, not what happens on hover or in special messages.
        Regex("""\.emote\.([\w-]+)\s*\{([^}]*)\}""").findAll(css).forEach { match ->
            val at = match.range.first
            val line = css.lastIndexOf('\n', at) + 1
            val alone = css.substring(line, at).isBlank()
            var before = at
            while (before > 0 && css[before - 1].isWhitespace()) before--
            val afterRule = before > 0 && css[before - 1] == '}'
            if (!alone && !afterRule) return@forEach
            rules.merge(match.groupValues[1], match.groupValues[2]) { a, b -> "$a;$b" }
        }
        val result = LinkedHashMap<String, Emote>()
        eachOf(list) { json ->
            val image = json.getJSONArray("image").getJSONObject(0)
            val name = json.getString("prefix")
            val rule = rules[name].orEmpty()
            val fullWidth = image.getInt("width")
            val height = image.getInt("height")
            val steps = Regex("""steps\((\d+)""").findAll(rule).maxOfOrNull { it.groupValues[1].toInt() } ?: 1
            val shown = Regex("""(?:^|[;\s])width:\s*([\d.]+)px""").findAll(rule).lastOrNull()?.groupValues?.get(1)?.toFloat()?.roundToInt()
            // The first rule gives the whole strip's size, a later one the size of a single frame.
            val isStrip = steps > 1 && shown != null && shown > 0 && shown * 2 <= fullWidth
            val width = if (isStrip) shown else fullWidth.coerceAtMost(height * 5)
            val count = if (isStrip) fullWidth / width else 1
            val time = Regex("""animation:[^;]*?([\d.]+)(ms|s)\b(?:\s*\*\s*(\d+))?""").find(rule)?.groupValues
            val millis = if (time == null) 1000f else
                time[1].toFloat() * (if (time[2] == "ms") 1 else 1000) * (time[3].toIntOrNull() ?: 1)
            // Where the strip sits once the animation is over.
            val rest = Regex("""background-position:\s*(?:calc\()?(-?[\d.]+)px(?:\s*\*\s*(-?\d+))?""").findAll(rule).lastOrNull()?.groupValues
            val offset = if (rest == null) 0f else -rest[1].toFloat() * (rest[2].toIntOrNull() ?: 1)
            val stay = rule.contains("forwards")
            result[name] = Emote(
                name, image.getString("url"), width, height,
                minOf(steps, count), (millis / steps).toLong().coerceAtLeast(16),
                if (stay) minOf(steps, count - 1) else Math.floorMod((offset / width).roundToInt(), count),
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
                json.getString("name"), json.optString("label"), image?.getString("url").orEmpty(),
                image?.getInt("width") ?: 0, image?.getInt("height") ?: 0, image == null || json.optBoolean("hidden"),
                runCatching { android.graphics.Color.parseColor(json.optString("color")) }.getOrNull(),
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

@Composable
fun EmoteImage(picture: Picture, emote: Emote, modifier: Modifier, animate: Boolean) {
    var frame by remember(emote) { mutableIntStateOf(emote.rest) }
    val drawable = picture.drawable
    if (animate && drawable != null) {
        LaunchedEffect(drawable) {
            if (drawable is AnimatedImageDrawable && !drawable.isRunning) drawable.start()
            if (emote.frames > 1) {
                // Short ones play a few times, long ones once.
                val rounds = (6000 / (emote.frames * emote.frameMillis)).toInt().coerceIn(1, 4)
                repeat(rounds * emote.frames) {
                    frame = it % emote.frames
                    delay(emote.frameMillis)
                }
                frame = emote.rest
            }
        }
    }
    Canvas(modifier) {
        val target = Rect(0, 0, size.width.toInt(), size.height.toInt())
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            val one = if (emote.frames > 1) emote.width.coerceAtMost(bitmap.width) else bitmap.width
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
        val bitmap = (picture.drawable as? BitmapDrawable)?.bitmap ?: return@Canvas
        val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
        val w = (size.width / scale).toInt()
        val h = (size.height / scale).toInt()
        val x = (bitmap.width - w) / 2
        val y = (bitmap.height - h) / 2
        val target = Rect(0, 0, size.width.toInt(), size.height.toInt())
        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, Rect(x, y, x + w, y + h), target, smooth) }
    }
}
