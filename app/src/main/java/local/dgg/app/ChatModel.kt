package local.dgg.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.security.MessageDigest

// What chat is made of: people, the parts of a message, the rows on screen, polls and cards.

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
