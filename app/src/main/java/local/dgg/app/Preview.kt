package local.dgg.app

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * What is behind a link: a picture, a YouTube video or a post on X. The same links as on the site get one.
 * Nothing is loaded before you tap, as loading a picture tells its website that you were there.
 */
class Preview private constructor(val link: LinkToken, private val kind: Kind, private val what: String) {
    private enum class Kind { PICTURE, VIDEO, POST }

    var title by mutableStateOf("")
        private set
    var by by mutableStateOf("")
        private set
    var text by mutableStateOf("")
        private set
    var picture by mutableStateOf<Drawable?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set

    /** Fetches what is behind the link, away from the main thread. Only what is shown is set there. */
    fun load() = worker.execute {
        try {
            when (kind) {
                Kind.PICTURE -> {
                    val shown = open(what)
                    mainHandler.post { picture = shown }
                }
                Kind.VIDEO -> {
                    val about = json("https://www.youtube.com/oembed?url=https%3A%2F%2Fyoutu.be%2F$what")
                    mainHandler.post {
                        title = about.optString("title")
                        by = about.optString("author_name")
                    }
                    about.optString("thumbnail_url").let { if (it.startsWith("https://")) show(it) }
                }
                Kind.POST -> {
                    val post = json("https://api.fxtwitter.com/status/$what").getJSONObject("tweet")
                    val author = post.getJSONObject("author")
                    mainHandler.post {
                        title = author.optString("name")
                        by = "@" + author.optString("screen_name")
                        text = post.optString("text")
                    }
                    val media = post.optJSONObject("media")?.optJSONArray("all")?.optJSONObject(0)
                    val url = media?.optString(if (media.optString("type") == "photo") "url" else "thumbnail_url").orEmpty()
                    if (url.startsWith("https://")) show(url)
                }
            }
        } catch (e: Exception) {
            mainHandler.post { failed = true }
        }
        mainHandler.post { loading = false }
    }

    /** The words are worth showing even if their picture can't be. */
    private fun show(url: String) {
        val shown = runCatching { open(url) }.getOrNull() ?: return
        mainHandler.post { picture = shown }
    }

    companion object {
        private val worker = Executors.newFixedThreadPool(2)
        private val youtube = Regex("""(?:youtube(?:-nocookie)?\.com/(?:watch\?(?:\S*&)?v=|shorts/|live/|embed/|v/)|youtu\.be/)([\w-]{11})""")
        private val imgur = setOf("imgur.com", "www.imgur.com", "m.imgur.com", "i.imgur.com")
        private val imgurPath = Regex("""/(\w{5,8})(?:\.(?:gifv|mp4))?""")
        private val shortHosts = setOf("catbox.moe", "files.catbox.moe", "kappalol.com", "kappa.gay", "kappa.soy")
        private val knownHosts = imgur + shortHosts + "pbs.twimg.com"
        private val ending = Regex("""\.(?:png|jpe?g|gif|webp|avif)$""", RegexOption.IGNORE_CASE)
        private val x = setOf("x.com", "www.x.com", "mobile.x.com", "twitter.com", "www.twitter.com", "mobile.twitter.com")
        private val post = Regex("""^/\w{1,15}/status/(\d{2,19})""")

        /** Null if this link has none. Other websites' pictures only count with [all]. */
        fun of(link: LinkToken, all: Boolean): Preview? {
            youtube.find(link.url)?.let { return Preview(link, Kind.VIDEO, it.groupValues[1]) }
            val url = Uri.parse(link.url)
            val host = url.host?.lowercase().orEmpty()
            val path = url.path.orEmpty()
            if (host in x) return post.find(path)?.let { Preview(link, Kind.POST, it.groupValues[1]) }
            if (!url.scheme.equals("https", true)) return null
            // Its pages aren't pictures themselves, but the picture has an address of its own.
            if (host in imgur) imgurPath.matchEntire(path)?.let { return Preview(link, Kind.PICTURE, "https://i.imgur.com/${it.groupValues[1]}l.jpg") }
            val picture = host in shortHosts && Regex("""/\w+""").matches(path) || (all || host in knownHosts) && ending.containsMatchIn(path)
            return if (picture) Preview(link, Kind.PICTURE, link.url) else null
        }

        private fun json(url: String) = JSONObject(String(download(url, 1_000_000)))

        private fun open(url: String): Drawable {
            val bytes = download(url, 20_000_000)
            return ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                // Bigger than the screen would only cost memory.
                val big = maxOf(info.size.width, info.size.height)
                if (big > 1600) decoder.setTargetSize(
                    (info.size.width * 1600L / big).toInt().coerceAtLeast(1), (info.size.height * 1600L / big).toInt().coerceAtLeast(1),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewSheet(home: HomeActivity, preview: Preview) {
    fun close() {
        if (home.preview === preview) home.preview = null
    }
    ModalBottomSheet(::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Look.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (preview.title.isNotEmpty()) Text(preview.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (preview.by.isNotEmpty()) Text(preview.by, color = Look.quiet, fontSize = 14.sp)
                if (preview.text.isNotEmpty()) Text(preview.text, fontSize = 15.sp)
                val picture = preview.picture
                if (picture != null) AndroidView(
                    factory = { ImageView(it).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER } },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).clip(RoundedCornerShape(12.dp)),
                    update = {
                        it.setImageDrawable(picture)
                        (picture as? AnimatedImageDrawable)?.start()
                    },
                )
                if (preview.loading) Text("Loading…", color = Look.quiet, fontSize = 14.sp)
                if (preview.failed) Text("There is no preview for this one.", color = Look.quiet, fontSize = 14.sp)
                Text(preview.link.url, color = Look.quiet, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ close(); home.openLink(preview.link.url) }, Modifier.weight(1f)) { Text("Open link") }
                preview.link.stream?.let { stream -> OutlinedButton({ close(); home.play(stream) }, Modifier.weight(1f)) { Text("Play in DGG") } }
            }
        }
    }
}
