package local.dgg.app

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// What there is to watch: Destiny's stream, what people in chat are watching, videos and events.

/** One thing to watch. [hash] is its short address on the site. */
class Watchable(
    val hash: String, val name: String, val title: String, val picture: String?, val platform: String,
    /** People from chat who are watching it. */
    val watchers: Int = 0,
    /** Everyone watching it. */
    val viewers: Int = 0,
    val live: Boolean = false, val time: Long = 0, val length: Long = 0, val url: String? = null,
)

class Happening(val name: String, val about: String, val where: String, val link: String?, val start: Long, val end: Long)

/** Destiny's stream, what chat is watching, videos and events. [wentLive] runs when the stream starts. */
class Streams(private val wentLive: () -> Unit) {
    var loaded by mutableStateOf(false)
        private set

    /** The list hasn't come after a few tries. */
    var waiting by mutableStateOf(false)
        private set
    var title by mutableStateOf("")
        private set

    /** The platforms he is live on. */
    var live by mutableStateOf<List<String>>(emptyList())
        private set

    /** His stream, wherever it is live. */
    var own by mutableStateOf(Own())
        private set
    var viewers by mutableStateOf(0)
        private set
    var startedAt by mutableStateOf(0L)
        private set
    var endedAt by mutableStateOf(0L)
        private set
    var preview by mutableStateOf<String?>(null)
        private set
    var hosting by mutableStateOf<Watchable?>(null)
        private set
    var watched by mutableStateOf<List<Watchable>>(emptyList())
        private set
    var videos by mutableStateOf<List<Watchable>>(emptyList())
        private set
    var past by mutableStateOf<List<Watchable>>(emptyList())
        private set
    var events by mutableStateOf<List<Happening>>(emptyList())
        private set

    /** Empty means Destiny's own stream. */
    var current by mutableStateOf("")

    /** What to call the thing being watched. */
    val nowPlaying get() = if (current.isEmpty()) title.ifEmpty { "Destiny" } else named(current)?.name ?: current.substringAfter('/')

    fun named(hash: String) = (listOfNotNull(hosting) + watched + videos + past).firstOrNull { it.hash == hash }

    fun handle(event: String, data: String) {
        try {
            val what = event.substringAfter(':')
            waiting = what == "waiting"
            when (what) {
                "streamInfo" -> info(JSONObject(data).getJSONObject("streams"))
                "hosting" -> hosting = if (data.startsWith("{")) embed(JSONObject(data)) else null
                "embeds" -> watched = objects(data).mapNotNull(::embed).distinctBy { it.hash }.sortedByDescending { it.watchers }
                "videos" -> videos = objects(data).mapNotNull(::video).distinctBy { it.hash }
                "youtubeVods" -> past = objects(data).mapNotNull(::video).distinctBy { it.hash }
                "events" -> events = objects(data).map {
                    Happening(
                        it.optString("name"), text(it, "description").orEmpty(), text(it, "location").orEmpty(),
                        text(it, "link"), timeOf(it.opt("start")), timeOf(it.opt("end")),
                    )
                }
            }
        } catch (e: JSONException) {
            EventLog.add("The stream list has changed and can't be read")
        }
    }

    private fun embed(json: JSONObject): Watchable? {
        val about = json.optJSONObject("mediaItem")?.optJSONObject("metadata") ?: json
        val id = text(json, "id") ?: return null
        val platform = text(json, "platform") ?: return null
        return Watchable(
            "#$platform/$id", text(about, "displayName") ?: id, text(about, "title").orEmpty(),
            text(about, "previewUrl") ?: text(about, "preview"), platform, json.optInt("count"),
            about.optInt("viewers"), about.optBoolean("live"), timeOf(about.opt("createdDate")),
        )
    }

    private fun video(json: JSONObject): Watchable? {
        val hash = json.optString("embedUrl").substringAfter('#', "").ifEmpty { return null }
        val start = timeOf(json.opt("streamStartTime"))
        val end = timeOf(json.opt("streamEndTime"))
        return Watchable(
            "#$hash", json.optString("title"), "", text(json, "mediumThumbnailUrl"), hash.substringBefore('/'),
            time = if (start > 0) start else timeOf(json.opt("publishDate")),
            length = if (start in 1 until end) end - start else 0, url = text(json, "url"),
        )
    }

    private fun info(streams: JSONObject) {
        val all = streams.keys().asSequence().toList().mapNotNull { name -> streams.optJSONObject(name)?.let { name to it } }
        val on = all.filter { it.second.optBoolean("live") }
        val started = loaded && live.isEmpty() && on.isNotEmpty()
        live = on.map { it.first }
        own = Own(on.mapNotNull { (name, about) -> text(about, "id")?.let { name to it } }.toMap())
        viewers = on.sumOf { it.second.optInt("viewers") }
        val best = (on.firstOrNull() ?: all.firstOrNull())?.second
        title = text(best, "status_text").orEmpty()
        preview = text(best, "preview")
        startedAt = timeOf(best?.opt("started_at"))
        endedAt = timeOf(best?.opt("ended_at"))
        loaded = true
        if (started) wentLive()
    }

    private fun objects(data: String) = if (data.startsWith("[")) Inbox.objectsIn(JSONArray(data)) else emptyList()
    private fun text(json: JSONObject?, name: String) = (json?.opt(name) as? String)?.ifBlank { null }

    companion object {
        private val short = Regex("""#?([a-z][a-z-]*)/([\w-]+(/[\w-]+)*)/?(\?t=\d+s?)?""")

        /** Turns a pasted link, or something like kick/name, into the site's short address. Null if it can't be shown. */
        fun hashOf(typed: String): String? {
            val text = typed.trim()
            short.matchEntire(text)?.let { return "#" + text.removePrefix("#").trimEnd('/') }
            val uri = Uri.parse(if ("://" in text) text else "https://$text")
            if (uri.isOpaque) return null
            val host = uri.host.orEmpty().lowercase().removePrefix("www.").removePrefix("m.")
            // The address of its own player has the name after a question mark.
            if (host == "player.angelthump.com") return uri.getQueryParameter("channel")?.let { "#angelthump/$it" }?.takeIf(short::matches)
            val path = uri.pathSegments
            val first = path.firstOrNull() ?: return null
            val second = path.getOrNull(1)
            fun video(id: String?) = id?.let { "youtube/$it" + (uri.getQueryParameter("t")?.let { t -> "?t=$t" } ?: "") }
            val found = when (host) {
                "youtube.com" -> video(uri.getQueryParameter("v") ?: second?.takeIf { first in setOf("live", "shorts", "embed") })
                "youtu.be" -> video(first)
                "twitch.tv" -> when {
                    first == "videos" -> second?.let { "twitch-vod/$it" }
                    second == "clip" -> path.getOrNull(2)?.let { "twitch-clip/$it" }
                    else -> "twitch/$first"
                }
                "clips.twitch.tv" -> "twitch-clip/$first"
                "kick.com" -> when {
                    uri.getQueryParameter("clip") != null || second == "clips" -> null
                    second == "videos" -> path.getOrNull(2)?.let { "kick-vod/$first/$it" }
                    else -> "kick/$first"
                }
                "rumble.com" -> second?.takeIf { first == "embed" }?.let { "rumble/$it" }
                "linkers.ooo" -> second?.takeIf { first == "user" }?.let { "linkers/$it" }
                "angelthump.com" -> "angelthump/$first"
                else -> if (Links.isSite(host)) uri.fragment?.takeIf(short::matches) else null
            }
            return found?.let { "#$it" }
        }

        /** The ordinary web address of something, if it has one. */
        fun urlOf(item: Watchable): String? {
            item.url?.let { return it }
            val id = item.hash.substringAfter('/')
            return when (item.platform) {
                "youtube", "youtube-live" -> "https://www.youtube.com/watch?v=" + id.replace("?t=", "&t=")
                "kick" -> "https://kick.com/$id"
                "twitch" -> "https://www.twitch.tv/$id"
                "twitch-vod" -> "https://www.twitch.tv/videos/$id"
                "linkers" -> "https://linkers.ooo/user/$id"
                "angelthump" -> "https://angelthump.com/$id"
                else -> null
            }
        }
    }
}
