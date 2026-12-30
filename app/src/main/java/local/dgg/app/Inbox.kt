package local.dgg.app

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

// Whispers and mentions: loading them from the site, and keeping them while the app is open.

/** Reads the site's times, which come as numbers or as text. 0 if it can't. */
fun timeOf(value: Any?): Long = when (value) {
    is Number -> value.toLong().let { if (it in 1..99_999_999_999) it * 1000 else it }
    is String -> value.toLongOrNull()?.let { timeOf(it) } ?: try {
        OffsetDateTime.parse(value.trim().replace(' ', 'T').replace(Regex("""([+-]\d{2})(\d{2})$"""), "$1:$2"))
            .toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        0
    }
    else -> 0
}

data class Conversation(val nick: String, val last: String, val time: Long, val fromMe: Boolean, val unread: Int)

/** One open conversation. */
class Talk(val nick: String) {
    /** Oldest first. */
    val messages = mutableStateListOf<Whisper>()
    var draft by mutableStateOf("")
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var more by mutableStateOf(false)
}

class Mention(val nick: String, val text: String, val time: Long, val tokens: List<Token>)

/** Whispers, and messages that mention you. Main thread only. */
class Inbox(private val home: HomeActivity) {
    private val chat get() = home.chat

    /** As the site counts them. */
    private var allUnread by mutableIntStateOf(0)

    /** Without those from people you ignore, as far as the list is loaded. */
    val unread get() = (allUnread - conversations.filter { chat.isIgnored(it.nick) }.sumOf { it.unread }).coerceAtLeast(0)
    val conversations = mutableStateListOf<Conversation>()
    var open by mutableStateOf<Talk?>(null)
        private set
    var search by mutableStateOf("")
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var more by mutableStateOf(false)
        private set

    /** Newest first. Null until loaded. */
    var mentions by mutableStateOf<List<Mention>?>(null)
        private set
    var mentionsError by mutableStateOf<String?>(null)
        private set
    var showMentions by mutableStateOf(false)

    private var next: JSONObject? = null
    private var request = 0
    private var nextKey = 0L
    private var account: String? = null
    private var listed = false

    /** True while you can really see the open conversation. */
    private val reading get() = home.visible && !home.floating && home.tab == HomeActivity.WHISPERS && !showMentions

    /** Chat has connected, maybe as someone else or after a gap. */
    fun connected(nick: String?) {
        if (nick != account) {
            // A tapped alert may have opened a conversation before chat was ready. Keep that.
            if (account != null) open = null
            account = nick
            conversations.clear()
            allUnread = 0
            mentions = null
            search = ""
        }
        listed = false
        if (nick == null) return
        countUnread()
        if (home.tab == HomeActivity.WHISPERS) load()
        open?.let { if (reading) loadThread(it) }
    }

    private fun countUnread() = home.link.fetch("/api/messages/unread-count") { body ->
        val count = objectOf(body)?.optJSONObject("data")?.optInt("count", -1) ?: -1
        if (count >= 0) allUnread = count
    }

    // ---- The list -------------------------------------------------------------------------

    /** Only asks the site if something may have changed since last time. */
    fun shown() {
        if (!listed && !loading) load()
    }

    fun searchFor(text: String) {
        search = text
        val mine = ++request
        // Wait until you stop typing.
        mainHandler.postDelayed({ if (mine == request) load() }, 300)
    }

    /**
     * Asks the site for conversations: the newest, or with [older] the next page. An answer that comes after
     * something else was asked, such as another search, is left out.
     */
    fun load(older: Boolean = false) {
        if (account == null) return
        val mine = ++request
        loading = true
        failed = false
        val address = Uri.Builder().path("/api/messages/conversations")
        if (search.isNotBlank()) address.appendQueryParameter("search", search.trim())
        val from = next
        if (older && from != null) {
            address.appendQueryParameter("last-timestamp", from.optString("timestamp"))
            address.appendQueryParameter("last-id", from.optString("id"))
        }
        home.link.fetch(address.build().toString()) { body ->
            if (mine != request) return@fetch
            loading = false
            val data = objectOf(body)?.optJSONObject("data")
            val results = data?.optJSONArray("results")
            if (results == null) {
                failed = true
                return@fetch
            }
            if (!older) conversations.clear()
            for (json in objectsIn(results)) {
                val nick = json.optString("username")
                if (nick.isEmpty() || conversations.any { it.nick.equals(nick, true) }) continue
                conversations += Conversation(
                    nick, json.optString("lastMessage"), timeOf(json.opt("timestamp")),
                    json.optBoolean("lastMessageFromMe"), json.optInt("unread"),
                )
            }
            next = data.optJSONObject("nextPageOffset")
            more = data.optBoolean("more") && next != null
            listed = search.isBlank()
        }
    }

    private fun update(nick: String, change: (Conversation) -> Conversation, toTop: Boolean) {
        val i = conversations.indexOfFirst { it.nick.equals(nick, true) }
        val old = if (i >= 0) conversations[i] else Conversation(nick, "", 0, false, 0)
        when {
            !toTop && i >= 0 -> conversations[i] = change(old)
            toTop && (i >= 0 || search.isBlank()) -> {
                if (i >= 0) conversations.removeAt(i)
                conversations.add(0, change(old))
            }
        }
    }

    // ---- One conversation -----------------------------------------------------------------

    fun openWith(nick: String) {
        showMentions = false
        home.tab = HomeActivity.WHISPERS
        val thread = open?.takeIf { it.nick.equals(nick, true) } ?: Talk(nick)
        open = thread
        loadThread(thread)
    }

    fun closeThread() {
        open = null
    }

    /** The conversation is on screen again. Fetches it if something arrived meanwhile. */
    fun seen() {
        val thread = open ?: return
        if (reading && conversations.any { it.nick.equals(thread.nick, true) && it.unread > 0 }) loadThread(thread)
    }

    /** The site marks a conversation as read when it is fetched. */
    fun loadThread(thread: Talk, older: Boolean = false) {
        if (thread.loading) return
        thread.loading = true
        thread.error = null
        val start = if (older) thread.messages.count { !it.failed } else 0
        val since = nextKey
        home.link.fetch("/api/messages/usr/${Uri.encode(thread.nick)}/inbox?s=$start") { body ->
            thread.loading = false
            val list = arrayOf(body)
            if (list == null) {
                thread.error = objectOf(body)?.optString("error")?.ifEmpty { null } ?: "Couldn't load this conversation."
                return@fetch
            }
            val loaded = objectsIn(list).reversed().map { json ->
                whisper(json.optString("from").equals(account, true), json.optString("message"), timeOf(json.opt("timestamp")))
            }
            if (!older) {
                val fresh = arrivals(thread.messages, loaded, since)
                thread.messages.clear()
                thread.messages.addAll(fresh)
            }
            thread.messages.addAll(0, loaded)
            thread.more = loaded.size >= PAGE
            markRead(thread.nick)
        }
    }

    private fun markRead(nick: String) {
        val count = conversations.firstOrNull { it.nick.equals(nick, true) }?.unread ?: 0
        allUnread = (allUnread - count).coerceAtLeast(0)
        if (count > 0) update(nick, { it.copy(unread = 0) }, toTop = false)
        // Without an up to date list, only the site knows how many there were.
        if (!listed || conversations.none { it.nick.equals(nick, true) }) countUnread()
        home.app.alerts.clearWhisper(nick)
    }

    private fun whisper(fromMe: Boolean, text: String, time: Long) =
        Whisper(nextKey++, fromMe, text, time, chat.tokens(text, null))

    fun received(nick: String, text: String, time: Long, id: String) {
        val thread = open?.takeIf { it.nick.equals(nick, true) }
        thread?.messages?.add(whisper(false, text, time))
        val read = thread != null && reading
        if (read) {
            if (id.isNotEmpty() && id != "null") home.link.fetch("/api/messages/msg/${Uri.encode(id)}/open", post = true) {}
        } else {
            allUnread++
        }
        update(nick, { Conversation(nick, text, time, false, if (read) 0 else it.unread + 1) }, toTop = true)
    }

    /** Called once the whisper is on its way. */
    fun sent(nick: String, text: String) {
        val now = System.currentTimeMillis()
        open?.takeIf { it.nick.equals(nick, true) }?.messages?.add(whisper(true, text, now))
        update(nick, { it.copy(last = text, time = now, fromMe = true) }, toTop = true)
    }

    /** Chat refused the last whisper. Gives the text back so it isn't lost. False if that conversation isn't open. */
    fun refused(nick: String, text: String, why: String): Boolean {
        listed = false
        val thread = open?.takeIf { it.nick.equals(nick, true) } ?: return false
        val i = thread.messages.indexOfLast { it.fromMe && it.text == text }
        if (i >= 0) thread.messages[i] = thread.messages[i].copy(failed = true)
        thread.error = why
        if (thread.draft.isEmpty()) thread.draft = text
        return true
    }

    // ---- Mentions -------------------------------------------------------------------------

    fun loadMentions() {
        val me = account ?: return
        mentionsError = null
        home.link.fetch("/api/chat/mentions?username=${Uri.encode(me)}&limit=29") { body ->
            val json = objectOf(body)
            val list = json?.optJSONArray("data")
            if (json == null || list == null && !json.optBoolean("success")) {
                mentionsError = "Couldn't load older mentions. The site only allows this every few seconds."
                if (mentions == null) mentions = emptyList()
                return@fetch
            }
            val loaded = objectsIn(list ?: JSONArray()).map { mention(it.optString("nick"), it.optString("text"), timeOf(it.opt("date"))) }
            // Mentions seen live may not be in the site's logs yet.
            val fresh = mentions.orEmpty().filter { old -> loaded.none { it.nick == old.nick && it.text == old.text } }
            mentions = (loaded + fresh).sortedByDescending { it.time }
            chat.learnLooks(loaded.map { it.nick })
        }
    }

    fun mentioned(nick: String, text: String, time: Long) {
        mentions = (listOf(mention(nick, text, time)) + mentions.orEmpty()).take(100)
    }

    /** What came before the emote list did gets its pictures now. */
    fun emotesChanged() {
        mentions = mentions?.map { mention(it.nick, it.text, it.time) }
        open?.messages?.let { all -> all.indices.forEach { i -> all[i] = all[i].let { it.copy(tokens = chat.tokens(it.text, null)) } } }
    }

    private fun mention(nick: String, text: String, time: Long) = Mention(nick, text, time, chat.tokens(text, null))

    companion object {
        private const val PAGE = 25

        fun objectOf(body: String?): JSONObject? = try {
            body?.let(::JSONObject)
        } catch (e: JSONException) {
            null
        }

        fun arrayOf(body: String?): JSONArray? = try {
            body?.let(::JSONArray)
        } catch (e: JSONException) {
            null
        }

        fun objectsIn(list: JSONArray): List<JSONObject> = (0 until list.length()).mapNotNull(list::optJSONObject)
    }
}
