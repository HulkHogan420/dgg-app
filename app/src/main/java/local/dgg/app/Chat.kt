package local.dgg.app

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

class Person(
    val nick: String, val features: List<String>, val roles: List<String>, val tier: Int, val patreon: Boolean, val id: Long = 0,
    /** The stream they are watching, such as kick/name. */
    val watching: String? = null,
) {
    val isModerator get() = "MODERATOR" in roles || "ADMIN" in roles || "admin" in features || "moderator" in features
    val isSubscriber get() = tier > 0 || "subscriber" in features
    val isBot get() = "bot" in features
}

sealed interface Token
data class Words(val text: String) : Token
data class EmoteToken(val name: String) : Token
/** [stream] is its short address if the app can play it. */
data class LinkToken(val text: String, val url: String, val warn: Boolean, val stream: String?) : Token

/** Someone's name. If not [sure], it may be an ordinary word, so it looks like one. */
data class NameToken(val text: String, val nick: String, val sure: Boolean) : Token
data class StreamToken(val hash: String) : Token

sealed interface Row {
    val key: Long
}

data class MessageRow(
    override val key: Long, val person: Person, val text: String, val time: Long, val tokens: List<Token>,
    val aboutMe: Boolean, val green: Boolean, val action: Boolean, val removed: Boolean = false, val shown: Boolean = false,
    /** The moderator who put a spotlight on it. */
    val spotlight: String? = null,
) : Row {
    /** How chat names this message when it is given a spotlight. */
    fun hash(): String = MessageDigest.getInstance("MD5")
        .digest("$time${person.id}${if (action) "/me " else ""}$text".toByteArray())
        .joinToString("") { "%02x".format(it) }
}

data class ComboRow(
    override val key: Long, val emote: String, val count: Int, val nicks: Set<String>,
    /** The names of its messages, in case one is given a spotlight, and who did that. */
    val hashes: List<String>, val spotlight: String? = null,
) : Row

/** [about] is the person it concerns. Tapping it opens their card. */
data class NoticeRow(override val key: Long, val text: String, val kind: Kind, val about: String? = null) : Row {
    enum class Kind { INFO, ERROR, MODERATION }
}

/** Something special, such as a whisper, donation, new subscriber or broadcast. */
data class EventRow(
    override val key: Long, val title: String, val tokens: List<Token>, val kind: Kind, val nick: String? = null,
    /** A few words for the bar of recent support. */
    val short: String = "", val until: Long = 0, val cents: Int = 0, val tier: Int = 0,
    /** Who got a gift to many people. */
    val givenTo: List<String> = emptyList(),
) : Row {
    enum class Kind { WHISPER, DONATION, SUB, BROADCAST, NEWS }
}

class Pinned(val id: String, val nick: String, val text: String, val tokens: List<Token>)

class Poll(
    val id: String, val question: String, val options: List<String>, val by: String, val weighted: Boolean,
    val length: Long, val endsAt: Long, hidden: Boolean, votes: List<Int>, total: Int, myVote: Int, canVote: Boolean,
) {
    /** The site hides the votes of some polls until the end. */
    var hidden by mutableStateOf(hidden)
    var votes by mutableStateOf(votes)
    var total by mutableIntStateOf(total)

    /** Counted from 1. 0 means not voted. */
    var myVote by mutableIntStateOf(myVote)
    var canVote by mutableStateOf(canVote)
    var ended by mutableStateOf(false)

    /** Closed with the X. */
    var closed by mutableStateOf(false)
    val winner get() = if (hidden || total == 0) -1 else votes.indexOf(votes.max())
    fun percent(i: Int) = if (total > 0) (votes[i] * 100f / total) else 0f
}

/** Someone in the list of people. */
class Present(val nick: String, val features: List<String>, val watching: String?)

/** What a user card shows. */
class Card(val nick: String) {
    var details by mutableStateOf<JSONObject?>(null)
    var problem by mutableStateOf<String?>(null)
    var older by mutableStateOf<List<Mention>?>(null)
    var olderStatus by mutableStateOf<String?>(null)
}

/** What is in chat right now, and what you can do there. Main thread only. */
class Chat(private val home: HomeActivity) {
    private val app get() = home.app
    private val assets get() = home.assets
    private val inbox get() = home.inbox
    private val settings get() = home.settings

    /** Oldest first. */
    val rows = mutableStateListOf<Row>()
    var me by mutableStateOf<Person?>(null)
        private set

    /** False until chat has said who we are, so a login button doesn't flash up while connecting. */
    var known by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var people by mutableIntStateOf(0)
        private set
    var pinned by mutableStateOf<Pinned?>(null)
        private set

    /** The pinned message, while it is hidden. */
    var pinnedAway by mutableStateOf<Pinned?>(null)
        private set
    var draft by mutableStateOf("")
    var poll by mutableStateOf<Poll?>(null)
        private set

    /** Recent donations and subs, for the bar at the top. */
    val support = mutableStateListOf<EventRow>()

    /** When your mute ends. */
    var mutedUntil by mutableLongStateOf(0)
        private set
    var card by mutableStateOf<Card?>(null)
        private set

    /** While set, everyone else is dimmed. */
    var focus by mutableStateOf<String?>(null)

    /** While on, people who watch something else are dimmed. */
    var sameStream by mutableStateOf(false)

    /** Everyone in chat. Null while the list is closed. */
    var present by mutableStateOf<List<Present>?>(null)

    /** Set by the screen: old messages aren't trimmed while you are reading back. */
    var readingBack = false

    /** The message at the bottom of the screen while reading back, and how far it is scrolled. Kept while chat isn't on screen. */
    var place: Pair<Long, Int>? = null
    val nicks = LinkedHashMap<String, String>()

    /** People who have said something, by lower case name. */
    private val seenPeople = object : LinkedHashMap<String, Person>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Person>) = size > 2000
    }

    private var nextKey = 0L
    private val seen = LinkedHashSet<String>()
    private var inHistory = false
    private var lastSent = ""

    /** Closed with the X. Remembered, because the site sends them again. */
    private var hiddenPin: String
        get() = home.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("hiddenPin", "").orEmpty()
        set(value) = home.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("hiddenPin", value).apply()
    private var closedPoll = ""
    private var toldPoll = ""

    /** What people said, for searching. Goes back further than the list on screen. */
    private val said = ArrayDeque<MessageRow>()

    /** What you are searching for. Null while not searching. */
    var search by mutableStateOf<String?>(null)
    private var spotlights = HashMap<String, String>()
    private var whisperedLast: Pair<String, String>? = null
    private var replyTo: String? = null
    private var massGift: EventRow? = null

    // ---- Events from chat -----------------------------------------------------------------

    fun handle(event: String, data: String) {
        try {
            when (event) {
                "HISTORY" -> {
                    inHistory = true
                    each(data) { name, text -> handle(name, text) }
                }
                "PAIDEVENTS" -> {
                    support.clear()
                    each(data) { name, text -> supportEvent(name, JSONObject(text))?.let(::addSupport) }
                }
                "PEOPLE" -> data.toIntOrNull()?.let { people = it }
                "CONNECTING" -> {
                    connected = false
                    // Chat sends these again if they are still there.
                    poll = null
                    pinned = null
                    pinnedAway = null
                }
                "CLOSE" -> {
                    if (connected) notice("Lost the connection. Reconnecting…")
                    connected = false
                    app.nativeChat = false
                }
                "ME" -> {
                    known = true
                    val before = me?.nick
                    me = if (data == "null") null else person(JSONObject(data))
                    if (me?.nick != before) mutedUntil = 0
                    settings.use(me?.nick)
                    syncedAt = SystemClock.elapsedRealtime()
                    sync.run()
                    inbox.connected(me?.nick)
                }
                "UPDATEUSER" -> JSONObject(data).let { if (it.optString("nick") == me?.nick) me = person(it) }
                "NAMES" -> names(JSONObject(data))
                "USERS" -> if (present != null) present = Inbox.objectsIn(JSONArray(data)).map { Present(it.optString("nick"), strings(it, "features"), watching(it)) }
                "REFRESHCHATASSETS" -> assets.load()
                "RELOAD" -> mainHandler.postDelayed({ home.site.reconnect() }, (4000..30_000).random().toLong())
                "PIN" -> pin(JSONObject(data))
                "SPOTLIGHTS" -> {
                    spotlights.clear()
                    if (data.startsWith("[")) Inbox.objectsIn(JSONArray(data)).forEach(::rememberSpotlight)
                    showSpotlights()
                }
                else -> if (data.startsWith("{")) handleObject(event, JSONObject(data))
            }
        } catch (e: JSONException) {
            // One odd message must never stop chat.
            EventLog.add("Chat sent a $event the app can't read")
        } finally {
            if (event == "HISTORY") inHistory = false
        }
    }

    /** A list of chat lines, each written as NAME {data}. */
    private fun each(data: String, use: (String, String) -> Unit) {
        if (!data.startsWith("[")) return
        val lines = JSONArray(data)
        for (i in 0 until lines.length()) {
            val line = lines.getString(i)
            val name = line.substringBefore(' ')
            use(name, line.drop(name.length + 1))
        }
    }

    private fun handleObject(event: String, json: JSONObject) {
        val nick = json.optString("nick")
        val text = json.optString("data")
        val time = json.optLong("timestamp")
        // After reconnecting, chat sends recent messages again.
        if (time > 0 && event !in quiet) {
            if (!seen.add(json.optString("uuid").ifEmpty { "$event $time $nick $text" })) return
            if (seen.size > 1000) seen.remove(seen.first())
        }
        when (event) {
            "MSG" -> {
                // It arrived, so it must not come back when something else is refused later.
                if (isMe(nick) && !inHistory) lastSent = ""
                message(person(json), text, time)
            }
            "PRIVMSG" -> whispered(nick, text, time, json.optString("messageid"))
            "PRIVMSGSENT" -> {
                whisperedLast = null
                lastSent = ""
            }
            "ERR" -> error(json)
            "MUTE" -> {
                val length = json.optLong("duration")
                val how = (if (length > 0) " for ${span(length)}" else "") + by(nick)
                if (isMe(text)) {
                    mutedUntil = time + length * 1000
                    notice("You have been muted$how.", NoticeRow.Kind.MODERATION)
                } else {
                    notice("$text was muted$how.", NoticeRow.Kind.MODERATION, text)
                }
                hide(text)
            }
            "BAN" -> {
                if (isMe(text)) {
                    notice("You have been banned${by(nick)}.", NoticeRow.Kind.MODERATION)
                    if (!inHistory) banInfo()
                } else {
                    notice("$text was banned${by(nick)}.", NoticeRow.Kind.MODERATION, text)
                }
                hide(text)
            }
            "UNMUTE", "UNBAN" -> {
                val what = if (event == "UNMUTE") "unmuted" else "unbanned"
                if (isMe(text)) mutedUntil = 0
                notice(
                    (if (isMe(text)) "You have been " else "$text was ") + "$what${by(nick)}.",
                    NoticeRow.Kind.MODERATION, text.takeUnless(::isMe),
                )
            }
            "DEATH" -> {
                if (isMe(nick)) mutedUntil = time + json.optLong("duration") * 1000
                hide(nick)
                notice("$nick $text", NoticeRow.Kind.MODERATION, nick)
            }
            "SUBONLY" -> notice("Subscriber only mode ${if (text == "on") "enabled" else "disabled"}${by(nick)}.", NoticeRow.Kind.MODERATION)
            "ADDPHRASE" -> notice("Phrase “$text” added.", NoticeRow.Kind.MODERATION)
            "REMOVEPHRASE" -> notice("Phrase “$text” removed.", NoticeRow.Kind.MODERATION)
            "BROADCAST" -> {
                val from = json.optJSONObject("user")?.optString("nick").orEmpty()
                add(EventRow(nextKey++, if (from.isEmpty() || from == "System") "Announcement" else from, tokens(text, null), EventRow.Kind.BROADCAST))
            }
            "GIFTSUB" -> if (!addToMassGift(json)) supported(event, json)
            "SUBSCRIPTION", "MASSGIFT", "DONATION" -> supported(event, json)
            "XPOST" -> add(
                EventRow(
                    nextKey++, "@${json.optString("handle")} posted on X",
                    tokens("${json.optString("text")} ${json.optString("url")}".trim(), null), EventRow.Kind.NEWS,
                ),
            )
            "SPOTLIGHT" -> { rememberSpotlight(json); showSpotlights() }
            "UNSPOTLIGHT" -> { spotlights.remove(json.optString("key")); showSpotlights() }
            "POLLSTART" -> if (!inHistory) startPoll(json)
            "POLLSTOP" -> if (!inHistory) endPoll(json)
            "VOTECAST" -> poll?.let { poll ->
                val quantity = json.optInt("quantity", 1)
                val i = json.optInt("vote") - 1
                if (!poll.hidden && i in poll.votes.indices) {
                    poll.votes = poll.votes.mapIndexed { n, votes -> if (n == i) votes + quantity else votes }
                }
                poll.total += quantity
            }
            "VOTECOUNTED" -> poll?.let {
                it.myVote = json.optInt("vote")
                it.canVote = false
            }
        }
    }

    private fun by(nick: String) = if (nick.isEmpty() || nick.equals("System", true)) "" else " by $nick"
    private fun isMe(nick: String) = me?.nick.equals(nick, ignoreCase = true)

    /** Website view shows chat too, so while you look at that there is nothing to tell. */
    private val alertsWanted get() = !inHistory && (!home.visible || home.floating) && (!app.website || app.floating)

    private fun person(json: JSONObject): Person {
        val nick = json.optString("nick")
        nicks[nick.lowercase()] = nick
        val person = Person(
            nick, strings(json, "features"), strings(json, "roles"),
            json.optJSONObject("subscription")?.optInt("tier") ?: 0, json.optBoolean("patreonMember"), json.optLong("id"), watching(json),
        )
        seenPeople[nick.lowercase()] = person
        return person
    }

    private fun strings(json: JSONObject, name: String) = json.optJSONArray(name)?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()

    private fun watching(json: JSONObject) = json.optJSONObject("watching")?.let { "${it.optString("platform")}/${it.optString("id")}".lowercase() }

    /** Opens the list of everyone in chat, or brings it up to date. */
    fun showPeople() {
        if (present == null) present = emptyList()
        home.site.askPeople()
    }

    /** What you are watching. The site knows it best, but not in the first moments. */
    private val myStream get() = me?.watching ?: home.streams.current.removePrefix("#").lowercase().ifEmpty { "kick/destiny" }

    fun watchesSame(person: Person?) = person != null && (isMe(person.nick) || person.watching == myStream ||
        // Nothing is on, so those who watch nothing are in the same place.
        person.watching == null && me?.watching == null && home.streams.current.isEmpty())

    fun personNamed(nick: String): Person? = seenPeople[nick.lowercase()]

    private fun names(json: JSONObject) {
        val list = json.getJSONArray("nicks")
        nicks.clear()
        for (i in 0 until list.length()) list.getString(i).let { nicks[it.lowercase()] = it }
        people = list.length()
        connected = true
        app.nativeChat = true
        notice("Connected as ${me?.nick ?: "Guest"}. ${String.format(Locale.US, "%,d", people)} people in chat.")
    }

    // ---- Messages -------------------------------------------------------------------------

    private fun message(person: Person, raw: String, time: Long) {
        val action = raw.startsWith("/me ")
        val text = if (action) raw.drop(4) else raw
        if (isIgnored(person.nick) || !isMe(person.nick) && hidesText(text)) return
        val aboutMe = isAboutMe(person, text)
        val fromFavorite = isFavorite(person)
        val green = text.startsWith(">") && (person.isSubscriber || person.isModerator)
        val row = MessageRow(
            nextKey++, person, text, time, tokens(text, person),
            aboutMe || fromFavorite, green, action,
        )
        said += row
        if (said.size > 3000) said.removeFirst()
        val last = rows.lastOrNull()
        val emote = assets.emotes[text]?.takeIf { !action && canUse(person, it) }
        if (emote != null) {
            if (last is ComboRow && last.emote == text) {
                val hash = row.hash()
                rows[rows.size - 1] = last.copy(
                    count = last.count + 1, nicks = last.nicks + person.nick, hashes = last.hashes + hash, spotlight = last.spotlight ?: spotlights[hash],
                )
                return
            }
            // Only counts if theirs was shown as an emote too, not as a word they can't use or an action.
            if (last is MessageRow && !last.action && !last.removed && last.tokens.singleOrNull() == EmoteToken(text)) {
                val hashes = listOf(last.hash(), row.hash())
                rows[rows.size - 1] = ComboRow(last.key, text, 2, setOf(last.person.nick, person.nick), hashes, hashes.firstNotNullOfOrNull(spotlights::get))
                return
            }
        }
        add(if (spotlights.isEmpty()) row else row.copy(spotlight = spotlights[row.hash()]))
        if (!aboutMe && !fromFavorite) return
        if (aboutMe && !inHistory) {
            inbox.mentioned(person.nick, text, time)
            home.popUp(PopUp("${person.nick} mentioned you", text, null))
        }
        if (alertsWanted && app.alerts.mentionsOn) {
            val named = me?.nick?.let { text.contains(it, true) } == true
            app.alerts.showMention(if (named) "${person.nick} mentioned you" else "${person.nick} said", text)
        }
    }

    private fun isAboutMe(person: Person, text: String) = !isMe(person.nick) && highlight?.containsMatchIn(text) == true
    private fun isFavorite(person: Person) = !isMe(person.nick) && person.nick.lowercase() in highlightNicks

    fun canUse(person: Person, emote: Emote) =
        person.isModerator || if (emote.patreon) person.patreon else emote.tier <= person.tier

    /** Splits text into words, emotes and links. Without a [person], every emote is allowed. */
    fun tokens(text: String, person: Person?): List<Token> {
        val result = ArrayList<Token>()
        val words = StringBuilder()
        fun flush() {
            if (words.isNotEmpty()) result += Words(words.toString())
            words.clear()
        }
        val warn = warning.containsMatchIn(text)
        text.split(' ').forEachIndexed { i, word ->
            if (i > 0) words.append(' ')
            val emote = assets.emotes[word]
            when {
                emote != null && (person == null || canUse(person, emote)) -> { flush(); result += EmoteToken(word) }
                else -> {
                    var from = 0
                    for (found in Finder.links(word, warn)) {
                        words.append(word, from, found.start)
                        flush()
                        result += found.token
                        from = found.end
                    }
                    if (from == 0) Finder.name(word, nicks)?.let {
                        flush()
                        result += it
                        from = it.text.length
                    }
                    words.append(word, from, word.length)
                }
            }
        }
        flush()
        return result
    }

    private fun notice(text: String, kind: NoticeRow.Kind = NoticeRow.Kind.INFO, about: String? = null) =
        add(NoticeRow(nextKey++, text, kind, about))

    private fun problem(text: String) = notice(text, NoticeRow.Kind.ERROR)

    private fun add(row: Row) {
        rows += row
        val limit = if (readingBack) 1500 else 300
        if (rows.size > limit + 20) rows.removeRange(0, rows.size - limit)
    }

    private fun changeMessages(change: (MessageRow) -> MessageRow) {
        for (i in rows.indices) {
            val row = rows[i]
            if (row is MessageRow) change(row).let { if (it !== row) rows[i] = it }
        }
    }

    /** Muted and banned people's messages are folded away. Tapping one shows it. */
    private fun hide(nick: String) {
        if (settings.removed != Settings.KEEP) said.removeAll { it.person.nick.equals(nick, true) }
        when (settings.removed) {
            Settings.REMOVE -> rows.removeAll { it is MessageRow && it.person.nick.equals(nick, true) }
            Settings.FOLD -> changeMessages { if (it.person.nick.equals(nick, true)) it.copy(removed = true) else it }
        }
    }

    /** Messages that arrived before the emote list did get their pictures now. */
    fun emotesChanged() {
        changeMessages { it.copy(tokens = tokens(it.text, it.person)) }
        for (i in rows.indices) {
            val row = rows[i] as? EventRow ?: continue
            rows[i] = row.copy(tokens = row.tokens.flatMap { if (it is Words) tokens(it.text, null) else listOf(it) })
        }
        pinned = pinned?.let { Pinned(it.id, it.nick, it.text, tokens(it.text, null)) }
        pinnedAway = pinnedAway?.let { Pinned(it.id, it.nick, it.text, tokens(it.text, null)) }
    }

    fun reveal(row: MessageRow) = changeMessages { if (it.key == row.key) it.copy(shown = !it.shown) else it }

    private fun pin(json: JSONObject) {
        val id = json.optString("uuid")
        val text = json.optString("data")
        val pin = if (text.isEmpty()) null else Pinned(id, json.optString("nick"), text, tokens(text, null))
        val away = pin != null && markOf(pin) == hiddenPin
        pinned = pin.takeIf { !away }
        pinnedAway = pin.takeIf { away }
    }

    fun hidePin() {
        val pin = pinned ?: return
        hiddenPin = markOf(pin)
        pinned = null
        pinnedAway = pin
    }

    fun showPin() {
        val pin = pinnedAway ?: return
        hiddenPin = ""
        pinnedAway = null
        pinned = pin
    }

    /** Tells one pinned message from another. */
    private fun markOf(pin: Pinned) = pin.id.ifEmpty { "${pin.nick} ${pin.text}" }

    /** Newest first. */
    fun find(text: String): List<Mention> {
        val wanted = text.trim().removePrefix("@")
        if (wanted.isEmpty()) return emptyList()
        return said.asReversed().asSequence()
            .filter { (it.text.contains(wanted, true) || it.person.nick.contains(wanted, true)) && !hides(it.person.nick, it.text) }
            .take(200).map { Mention(it.person.nick, it.text, it.time, it.tokens) }.toList()
    }

    private fun rememberSpotlight(json: JSONObject) {
        spotlights[json.optString("key")] = json.optString("spotlightedBy")
    }

    private fun showSpotlights() {
        changeMessages {
            val by = if (spotlights.isEmpty()) null else spotlights[it.hash()]
            if (by != it.spotlight) it.copy(spotlight = by) else it
        }
        for (i in rows.indices) {
            val row = rows[i] as? ComboRow ?: continue
            val by = row.hashes.firstNotNullOfOrNull(spotlights::get)
            if (by != row.spotlight) rows[i] = row.copy(spotlight = by)
        }
    }

    // ---- Donations and subs ---------------------------------------------------------------

    private fun supportEvent(event: String, json: JSONObject): EventRow? {
        val nick = json.optJSONObject("user")?.optString("nick").orEmpty().ifEmpty { json.optString("nick") }.ifEmpty { "Someone" }
        val tier = json.optInt("tier")
        val label = json.optString("tierLabel").ifEmpty { "Tier $tier" }
        val streak = json.optInt("streak")
        val quantity = json.optInt("quantity")
        val cents = json.optInt("amount")
        val (title, short) = when (event) {
            "SUBSCRIPTION" -> "$nick is now a $label subscriber" + (if (streak > 0) "\n$streak month streak" else "") to label
            "GIFTSUB" -> {
                val to = json.optJSONObject("recipient")?.optString("nick").orEmpty().ifEmpty { "someone" }
                "$nick gifted $to a $label subscription" to "gift"
            }
            "MASSGIFT" -> "$nick gifted $quantity $label ${if (quantity == 1) "sub" else "subs"} to the community" to if (quantity == 1) "1 gift" else "$quantity gifts"
            "DONATION" -> String.format(Locale.US, "$%,.2f", cents / 100.0).let { "$nick donated $it" to it }
            else -> return null
        }
        val text = json.optString("data").takeIf { it != "null" }.orEmpty()
        return EventRow(
            nextKey++, title, if (text.isEmpty()) emptyList() else tokens(text, null),
            if (event == "DONATION") EventRow.Kind.DONATION else EventRow.Kind.SUB, nick, short,
            json.optLong("expirationTimestamp"), if (event == "DONATION") cents else 0, tier,
        )
    }

    private fun supported(event: String, json: JSONObject) {
        val row = supportEvent(event, json) ?: return
        add(row)
        massGift = if (event == "MASSGIFT") row else null
        // Those from before connecting come in a list of their own.
        if (!inHistory) addSupport(row)
    }

    private fun addSupport(row: EventRow) {
        support.removeAll { it.until < System.currentTimeMillis() }
        if (row.until > System.currentTimeMillis()) support.add(0, row)
    }

    fun forgetOldSupport() {
        support.removeAll { it.until < System.currentTimeMillis() }
    }

    /** A gift to many people also arrives once per person. Those are listed on the gift itself. */
    private fun addToMassGift(json: JSONObject): Boolean {
        val gift = massGift ?: return false
        if (!json.optBoolean("fromMassGift") || json.optJSONObject("user")?.optString("nick") != gift.nick) return false
        val to = json.optJSONObject("recipient")?.optString("nick") ?: return false
        val i = rows.indexOfLast { it.key == gift.key }
        if (i < 0) return false
        val row = rows[i] as EventRow
        rows[i] = row.copy(givenTo = row.givenTo + to)
        return true
    }

    // ---- Polls ----------------------------------------------------------------------------

    private fun startPoll(json: JSONObject) {
        val options = json.optJSONArray("options")?.let { a -> List(a.length()) { a.getString(it) } }?.takeIf { it.isNotEmpty() } ?: return
        val totals = json.optJSONArray("totals")
        val length = json.optLong("time")
        // Compare the site's clock with itself, as this phone's may differ.
        val passed = (timeOf(json.opt("now")) - timeOf(json.opt("start"))).coerceIn(0, length)
        val id = "${json.opt("start")} ${json.optString("question")}"
        poll = Poll(
            id, json.optString("question"), options, json.optString("nick"), json.optBoolean("weighted"),
            length, System.currentTimeMillis() + length - passed, json.optBoolean("hidden"),
            options.indices.map { totals?.optInt(it) ?: 0 }, json.optInt("totalvotes"),
            json.optInt("myvote").coerceAtLeast(0), json.optBoolean("canvote", true),
        ).also { it.closed = id == closedPoll }
        // Chat sends a running poll again after reconnecting.
        if (id != toldPoll) home.popUp(PopUp("New poll", json.optString("question"), null))
        toldPoll = id
    }

    private fun endPoll(json: JSONObject) {
        val poll = poll ?: return
        if (poll.ended) return
        json.optJSONArray("totals")?.let { totals ->
            poll.votes = poll.options.indices.map(totals::optInt)
            poll.total = json.optInt("totalvotes", poll.total)
            poll.hidden = false
        }
        poll.ended = true
        val winner = poll.winner
        val result = if (winner < 0) "" else " “${poll.options[winner]}” won with ${poll.percent(winner).roundToInt()}% of ${poll.total} votes."
        notice("Poll ended: ${poll.question}$result")
        mainHandler.postDelayed({ if (this.poll === poll) this.poll = null }, 12_000)
    }

    fun closePoll(poll: Poll) {
        poll.closed = true
        closedPoll = poll.id
    }

    /** [option] is counted from 1. */
    fun vote(option: Int) {
        val poll = poll ?: return
        when {
            poll.ended -> Unit
            poll.canVote -> {
                lastSent = ""
                home.link.send("CASTVOTE", JSONObject().put("vote", option.toString()))
            }
            else -> problem("You have already voted.")
        }
    }

    // ---- People ---------------------------------------------------------------------------

    private var ignoredNames = emptySet<String>()
    private var highlightNicks = emptySet<String>()

    /** Your name and any words you chose to highlight. */
    private var highlight: Regex? = null

    fun isIgnored(nick: String) = nick.lowercase() in ignoredNames
    val ignored get() = settings.ignored.sorted()

    /** For the lists of whispers and mentions. */
    fun hides(nick: String, text: String) = isIgnored(nick) || !isMe(nick) && hidesText(text)

    private fun hidesText(text: String) = settings.hideNsfw && nsfw.containsMatchIn(text) ||
        settings.hideNsfl && nsfl.containsMatchIn(text) ||
        settings.hideMentionsOfIgnored && text.lowercase().split(notWord).any { it.isNotEmpty() && isIgnored(it) }

    /** Runs whenever a setting changes, here or on the site. */
    fun settingsChanged() {
        ignoredNames = settings.ignored.map(String::lowercase).toSet()
        rows.removeAll { it is MessageRow && isIgnored(it.person.nick) }
        rows.removeAll { it is MessageRow && !isMe(it.person.nick) && hidesText(it.text) }
        highlightNicks = settings.people.map(String::lowercase).toSet()
        val all = listOfNotNull(me?.nick?.takeIf { settings.highlightMe }) + settings.words
        highlight = if (all.isEmpty()) null else
            Regex(all.joinToString("|", """(?<!\w)(""", """)(?!\w)""") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
        // Messages already here too, such as those from before the app opened.
        changeMessages {
            val on = isAboutMe(it.person, it.text) || isFavorite(it.person)
            if (on != it.aboutMe) it.copy(aboutMe = on) else it
        }
    }

    private val sync = SettingsSync({ home.link }, settings, { me?.nick }, { wait, what -> mainHandler.postDelayed(what, wait) }, EventLog::add)
    private var syncedAt = 0L

    private val saveSoon = Runnable { sync.run() }

    /** Waits a moment, so several quick changes are saved in one go. */
    fun settingsEdited() {
        mainHandler.removeCallbacks(saveSoon)
        mainHandler.postDelayed(saveSoon, 1000)
    }

    /** Back in the app. Something may have been changed on the site. */
    fun checkSettings() {
        if (SystemClock.elapsedRealtime() - syncedAt < 60_000) return
        syncedAt = SystemClock.elapsedRealtime()
        sync.run(1)
    }

    /** After logging out. */
    fun forgetSite() = settings.forget()

    fun ignore(nick: String, on: Boolean) {
        if (on && (isMe(nick) || personNamed(nick)?.isBot == true)) return problem("You can't ignore $nick.")
        settings.setInList(Settings.IGNORED, nick.lowercase(), on)
        notice(if (on) "Ignoring $nick." else "No longer ignoring $nick.")
    }

    fun openCard(nick: String) {
        val card = Card(nicks[nick.lowercase()] ?: nick)
        this.card = card
        load(card)
    }

    fun load(card: Card) {
        home.link.fetch("/api/chat/userinfo?username=${Uri.encode(card.nick)}") { body ->
            val json = Inbox.objectOf(body)
            card.details = json?.optJSONObject("data")
            if (card.details == null) card.problem = if (json == null) "Couldn't load their details." else "No account with that name was found."
        }
    }

    fun closeCard() {
        card = null
    }

    fun loadOlder(card: Card) {
        card.olderStatus = "Loading…"
        home.link.fetch("/api/chat/stalk?username=${Uri.encode(card.nick)}&limit=20") { body ->
            val json = Inbox.objectOf(body)
            val lines = json?.optJSONObject("data")?.optJSONArray("lines")
            if (lines == null) {
                card.olderStatus = "Couldn't load them. The site only allows this every few seconds."
                return@fetch
            }
            card.older = Inbox.objectsIn(lines).map {
                val text = it.optString("text")
                Mention(card.nick, text, timeOf(it.opt("timestamp")), tokens(text, null))
            }.sortedByDescending { it.time }
            card.olderStatus = if (card.older.isNullOrEmpty()) "No older messages found." else null
        }
    }

    /** What they said since the app connected, newest first. */
    fun messagesFrom(nick: String) = rows.filter { it is MessageRow && it.person.nick.equals(nick, true) }.map { it as MessageRow }.reversed()

    private fun banInfo() = home.link.fetch("/api/chat/me/ban") { body ->
        val json = Inbox.objectOf(body)
        when {
            json != null && json.has("starttimestamp") -> {
                val ends = timeOf(json.opt("endtimestamp"))
                val until = if (ends > 0) "It ends on ${dateTime(ends)}." else "It has no end date."
                val reason = json.optString("reason").takeIf { it.isNotBlank() && it != "null" }?.let { " Reason: $it" }.orEmpty()
                notice("Your ban: $until$reason You can appeal from You > Profile.", NoticeRow.Kind.MODERATION)
            }
            body?.contains("bannotfound") == true -> notice("You have no active bans.")
            else -> problem("Couldn't load your ban details. Look in You > Profile.")
        }
    }

    // ---- Sending --------------------------------------------------------------------------

    private fun whispered(nick: String, text: String, time: Long, id: String) {
        if (isIgnored(nick)) return
        replyTo = nick
        inbox.received(nick, text, time, id)
        if (home.tab != HomeActivity.WHISPERS && settings.whispersInChat) add(EventRow(nextKey++, "$nick whispered", tokens(text, null), EventRow.Kind.WHISPER, nick))
        // Only the name, as others may be watching the video too.
        home.popUp(PopUp("Whisper from $nick", "", nick))
        if (alertsWanted && app.alerts.whispersOn) app.alerts.showWhisper(nick, text)
    }

    /** Gives the reason if it could not be sent. */
    fun whisper(nick: String, text: String): String? {
        when {
            text.isBlank() -> return "Write a message first."
            isMe(nick) -> return "You can't whisper to yourself."
            !connected -> return "Not connected yet. Try again in a moment."
        }
        lastSent = ""
        home.link.send("PRIVMSG", JSONObject().put("nick", nick).put("data", text))
        whisperedLast = nick to text
        replyTo = nick
        inbox.sent(nick, text)
        return null
    }

    private fun error(json: JSONObject) {
        val code = json.optString("description")
        val left = json.optLong("muteTimeLeft")
        if (code == "muted" && left > 0) mutedUntil = System.currentTimeMillis() + left * 1000
        val text = when (code) {
            "muted" -> "You are muted for ${span(left)}."
            "bannedphrase" -> "Blocked, because it contains a banned phrase: “${json.optString("filtered")}”."
            else -> errors[code] ?: "Chat says: $code"
        }
        val whisper = whisperedLast
        whisperedLast = null
        val shown = whisper != null && inbox.refused(whisper.first, whisper.second, text)
        if (whisper != null && (!home.visible || home.floating)) app.alerts.replyFailed(whisper.first, text)
        if (shown && home.tab == HomeActivity.WHISPERS) return
        problem(text)
        // Give a rejected message back instead of losing it.
        // A whisper goes back with its name in front, so it can't end up in chat by accident.
        val back = if (whisper == null || shown) lastSent else "/w ${whisper.first} ${whisper.second}"
        if (draft.isEmpty() && code != "duplicate") draft = back
        lastSent = ""
    }

    fun mention(nick: String) {
        draft = "${draft.trimEnd()} $nick ".trimStart()
    }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty()) return
        if (text.startsWith("/") && !text.startsWith("/me ")) {
            if (command(text.drop(1).split(Regex("\\s+"), limit = 3))) draft = ""
            return
        }
        if (!connected) return problem("Not connected yet. Try again in a moment.")
        val number = text.toIntOrNull()
        val poll = poll
        if (poll != null && !poll.ended && number != null && number in 1..poll.options.size) {
            vote(number)
        } else {
            home.link.send("MSG", JSONObject().put("data", text))
            lastSent = text
        }
        draft = ""
    }

    /** The site's way of writing it: a name, then maybe a colour, then maybe a note. */
    private fun tag(nick: String?, rest: String): Boolean {
        if (nick == null) {
            home.tab = HomeActivity.YOU
            home.page = Page.NOTES
            return true
        }
        val wrong = if (!Regex("""\w{3,20}""").matches(nick)) "Write it like this: /tag name green a note" else if (isMe(nick)) "You can't tag yourself." else null
        if (wrong != null) {
            problem(wrong)
            return false
        }
        val old = settings.tags[nick.lowercase()]
        val color = rest.substringBefore(' ').lowercase().takeIf { it in Tag.colors }
        val note = (if (color == null) rest else rest.substringAfter(' ', "")).trim()
        settings.setTag(nick, Tag(color ?: old?.color ?: Tag.colors.keys.random(), note.ifEmpty { old?.note.orEmpty() }.take(100)))
        notice("Saved your note on $nick.", about = nick)
        return true
    }

    /** True if it is done and the box can be emptied. */
    private fun command(parts: List<String>): Boolean {
        val name = parts[0].lowercase()
        val who = parts.getOrNull(1)
        when (name) {
            "w", "whisper", "msg", "message", "tell", "t", "notify" -> {
                val text = parts.getOrNull(2)
                val wrong = if (who == null || text == null) "Write it like this: /w name message" else whisper(who, text)
                if (wrong != null) problem(wrong) else if (who != null) {
                    lastSent = "/w $who $text"
                    notice("To $who: $text", about = who)
                }
                return wrong == null
            }
            "r", "reply" -> {
                val to = replyTo
                val text = parts.drop(1).joinToString(" ")
                if (to == null) problem("No one to reply to yet.") else draft = "/w $to $text"
                return to == null && text.isEmpty()
            }
            "ignore", "unignore" -> if (who != null) ignore(who, name == "ignore") else {
                notice(if (ignored.isEmpty()) "You aren't ignoring anyone." else "Ignoring: ${ignored.joinToString()}")
            }
            "stalk", "s" -> if (who == null) problem("Write it like this: /stalk name") else {
                openCard(who)
                card?.let(::loadOlder)
            }
            "mentions", "m" -> {
                home.tab = HomeActivity.WHISPERS
                inbox.showMentions = true
            }
            "baninfo" -> banInfo()
            "showpoll", "showvote" -> if (poll == null) notice("There is no poll right now.") else {
                closedPoll = ""
                poll?.closed = false
            }
            "find", "search" -> search = parts.drop(1).joinToString(" ")
            "tag" -> return tag(who, parts.getOrNull(2).orEmpty())
            "untag" -> if (who == null) problem("Write it like this: /untag name") else {
                settings.setTag(who, null)
                notice("Removed your note on $who.")
            }
            "help" -> notice(
                "/w name message, /r, /me, /ignore name, /unignore name, /stalk name, /mentions, /find word, /tag name note, /untag name, /showpoll, /baninfo. " +
                    "Other commands work in You > Website view.",
            )
            else -> {
                problem("/$name isn't in the app. You can use it in You > Website view.")
                return false
            }
        }
        return true
    }

    companion object {
        private val nsfw = Regex("""\bNSFW\b""", RegexOption.IGNORE_CASE)
        private val nsfl = Regex("""\bNSFL\b""", RegexOption.IGNORE_CASE)
        private val warning = Regex("""\b(NSFW|NSFL|SPOILERS)\b""", RegexOption.IGNORE_CASE)
        private val notWord = Regex("""\W+""")
        private val quiet = setOf("ERR", "PRIVMSGSENT", "VOTECOUNTED", "VOTECAST")

        /** Such as "10 minutes" or "2 days". */
        fun span(seconds: Long): String {
            val (amount, unit) = when {
                seconds < 60 -> seconds to "second"
                seconds < 3600 -> (seconds + 30) / 60 to "minute"
                seconds < 86_400 -> (seconds + 1800) / 3600 to "hour"
                else -> (seconds + 43_200) / 86_400 to "day"
            }
            return "$amount $unit${if (amount == 1L) "" else "s"}"
        }

        fun dateTime(time: Long): String =
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(time))

        private val errors = mapOf(
            "nopermission" to "You don't have permission to do that.",
            "needlogin" to "Log in first.",
            "msgempty" to "The message is empty.",
            "msgtoolong" to "That's too long. The limit is 512 characters.",
            "invalidmsg" to "Chat couldn't accept that message.",
            "throttled" to "Slow down a little. You're sending too fast.",
            "duplicate" to "That's the same as your last message.",
            "submode" to "Chat is in subscriber only mode.",
            "banned" to "You are banned from chat. See your profile for details.",
            "privmsgbanned" to "You can't whisper while banned.",
            "privmsgaccounttooyoung" to "Your account is too new to whisper.",
            "toomanyconnections" to "Too many chats open. Close one on another device.",
            "notfound" to "No one by that name was found.",
            "notconnected" to "Not connected. Reconnecting…",
            "alreadyvoted" to "You have already voted.",
            "nochatting" to "Your account can't chat yet. Pick a username on your profile first.",
        )
    }
}
