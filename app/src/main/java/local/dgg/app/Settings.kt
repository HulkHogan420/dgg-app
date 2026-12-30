package local.dgg.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.reflect.KProperty

/** Your own colour and note for someone. Only you see it. */
class Tag(val color: String, val note: String) {
    companion object {
        /** The site's colours. */
        val colors = linkedMapOf(
            "green" to 0xFF4CAF50, "yellow" to 0xFFFFEB3B, "orange" to 0xFFFF9800, "red" to 0xFFF44336, "purple" to 0xFF9C5BD6,
            "blue" to 0xFF3F7BF5, "sky" to 0xFF4FC3F7, "lime" to 0xFFB6E34B, "pink" to 0xFFF48FB1, "black" to 0xFF6B7280,
        )
    }
}

/**
 * Chat settings. They are your settings on the site, and changes are saved there too. Until a change is
 * saved it is kept on this phone and already counts here. Names match the site's own.
 */
class Settings(context: Context, private val changed: () -> Unit, private val edited: () -> Unit) {
    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)

    // ---- The copy from the site -----------------------------------------------------------

    private val account = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    /** Whose settings these are. Empty while logged out. */
    private var owner = ""

    /** What the site had last time, or null if that isn't known. */
    var copy: JSONArray? = null
        private set

    /** Changes the site doesn't have yet. */
    var waiting by mutableStateOf<List<JSONObject>>(emptyList())
        private set
    private var site by mutableStateOf<Map<String, Any?>>(emptyMap())

    /** Your notes on people, by lower case name. */
    var tags by mutableStateOf<Map<String, Tag>>(emptyMap())
        private set

    init {
        keepOldChanges(context)
        waiting = saved("")
        refresh()
    }

    private fun saved(nick: String) = Inbox.arrayOf(account.getString("changes $nick", null))?.let(Inbox::objectsIn).orEmpty()

    private fun keep(list: List<JSONObject>) {
        waiting = list
        account.edit().putString("changes $owner", JSONArray(list).toString()).apply()
    }

    /** Someone logged in, or out. Changes made while logged out go along to the account. */
    fun use(nick: String?) {
        val name = nick.orEmpty().lowercase()
        if (name != owner) {
            val before = if (owner.isEmpty()) waiting else emptyList()
            owner = name
            copy = SiteCopy.read(account.getString("copy $name", null))
            keep(before.fold(saved(name), SiteCopy::plus))
            if (before.isNotEmpty()) account.edit().remove("changes ").apply()
        }
        refresh()
        changed()
    }

    /** The site's own list as it is now. [done] are the changes that are in it. */
    fun fromSite(list: JSONArray, done: List<JSONObject> = emptyList()) {
        copy = list
        val edit = account.edit().putString("copy $owner", list.toString())
        // The very first one is kept for good, in case something ever has to be put back.
        if (!account.contains("first $owner")) edit.putString("first $owner", list.toString())
        edit.apply()
        if (done.isNotEmpty()) keep(waiting.filterNot { change -> done.any { it === change } })
        refresh()
        changed()
    }

    fun forget() = account.edit().remove("copy $owner").apply()

    private fun change(vararg changes: JSONObject) {
        keep(changes.fold(waiting, SiteCopy::plus))
        refresh()
        changed()
        edited()
    }

    private fun refresh() {
        val all = SiteCopy.with(copy ?: JSONArray(), waiting)
        site = (0 until all.length()).associate { i -> all.getJSONArray(i).let { it.getString(0) to it.get(1) } }
        fun pairs(name: String) = (site[name] as? JSONArray)?.let { list ->
            (0 until list.length()).mapNotNull(list::optJSONArray).associate { it.optString(0).lowercase() to it.optString(1) }
        }.orEmpty()
        val notes = pairs("taggednotes")
        tags = pairs("taggednicks").mapValuesTo(sortedMapOf()) { (nick, color) -> Tag(color, notes[nick].orEmpty()) }
    }

    /** Up to version 1.5, changes stayed on the phone. They are saved to the site like any other now. */
    private fun keepOldChanges(context: Context) {
        if (account.contains("moved")) return
        val notes = context.getSharedPreferences("tags", Context.MODE_PRIVATE)
        val ignored = context.getSharedPreferences("ignored", Context.MODE_PRIVATE)
        val found = ArrayList<JSONObject>()
        for (name in flags) if (prefs.contains(name)) found += SiteCopy.set(name, prefs.getBoolean(name, false))
        // Only additions: what is missing here may have been added on the site since.
        for (name in listOf("customhighlight", "highlightnicks")) prefs.getStringSet(name, null)?.forEach { found += SiteCopy.add(name, it) }
        ignored.getStringSet("add", null)?.forEach { found += SiteCopy.add("ignorenicks", it) }
        ignored.getStringSet("remove", null)?.forEach { found += SiteCopy.remove("ignorenicks", it) }
        for ((nick, value) in notes.all) {
            val text = value as? String ?: continue
            if (text.isEmpty()) found += listOf(SiteCopy.drop("taggednicks", nick), SiteCopy.drop("taggednotes", nick))
            else found += listOf(SiteCopy.put("taggednicks", nick, text.substringBefore(' ')), note(nick, text.substringAfter(' ', "")))
        }
        account.edit().putString("changes ", JSONArray(found).toString()).putBoolean("moved", true).commit()
        prefs.edit().apply { (flags + "customhighlight" + "highlightnicks").forEach(::remove) }.apply()
        notes.edit().clear().apply()
        ignored.edit().clear().apply()
    }

    // ---- Notes on people ------------------------------------------------------------------

    private fun note(nick: String, note: String) =
        if (note.isEmpty()) SiteCopy.drop("taggednotes", nick) else SiteCopy.put("taggednotes", nick, note)

    fun setTag(nick: String, tag: Tag?) {
        val name = nick.lowercase()
        if (tag == null) change(SiteCopy.drop("taggednicks", name), SiteCopy.drop("taggednotes", name))
        else change(SiteCopy.put("taggednicks", name, tag.color), note(name, tag.note))
    }

    // ---- Lists ----------------------------------------------------------------------------

    fun texts(name: String) = (site[name] as? JSONArray)
        ?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().filter(String::isNotBlank)

    /** Words and people whose messages stand out. */
    val words get() = texts(WORDS)
    val people get() = texts(PEOPLE)
    val ignored get() = texts(IGNORED)
    val favorites get() = texts(FAVORITES)

    fun setInList(name: String, item: String, on: Boolean) = change(if (on) SiteCopy.add(name, item) else SiteCopy.remove(name, item))

    // ---- Switches -------------------------------------------------------------------------

    /** Goes up when something kept only on this phone changes, so the screens redraw. */
    private var version by mutableIntStateOf(0)

    var showTime by Flag("showtime", false)
    var hideBadges by Flag("hideflairicons", false)
    var hideMentionsOfIgnored by Flag("ignorementions", false)
    var fullLinks by Flag("showentireurl", false)
    var hideNsfw by Flag("hidensfw", false)
    var hideNsfl by Flag("hidensfl", false)
    var censor by Flag("censorbadwords", false)
    var foldPolls by Flag("collapsepolls", false)
    var stillEmotes by Flag("disableanimations", false)
    var highlightMe by Flag("highlight", true)
    var focusMentions by Flag("focusmentioned", false)
    var suggest by Flag("autocompletehelper", true)
    var previewAll by Flag("previewallimages", false)

    // These work differently from the site, so they stay on this phone.
    var whispersInChat by Flag("whispersInChat", true, follow = false)
    var alwaysMoving by Flag("alwaysMoving", false, follow = false)
    var chatLeft by Flag("chatLeft", false, follow = false)
    var popups by Flag("popups", true, follow = false)
    var titleStays by Flag("titleStays", false, follow = false)

    /** The whole screen is for chat, and nothing plays. */
    var videoHidden by Flag("videoHidden", false, follow = false)

    /** Beside the video: 0 is narrow, 1 normal, 2 wide. */
    var width: Int
        get() = version.let { prefs.getInt("width", 1) }
        set(value) = save { putInt("width", value) }

    /** Where Destiny's own stream opens. */
    var platform: Int
        get() = version.let { prefs.getInt("platform", LAST_USED) }
        set(value) = save { putInt("platform", value) }

    /** What the site calls it. Null to leave it at the last one used. */
    val platformName get() = when (platform) {
        YOUTUBE -> "youtube"
        KICK -> "kick"
        else -> null
    }
    var removed: Int
        get() = version.let { prefs.getInt("removed", FOLD) }
        set(value) = save { putInt("removed", value) }
    var size: Float
        get() = version.let { prefs.getFloat("size", 1f) }
        set(value) = save { putFloat("size", value) }

    private fun save(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        version++
        changed()
    }

    private inner class Flag(val name: String, val normal: Boolean, val follow: Boolean = true) {
        operator fun getValue(owner: Any, property: KProperty<*>): Boolean =
            if (follow) site[name] as? Boolean ?: normal else version.let { prefs.getBoolean(name, normal) }

        operator fun setValue(owner: Any, property: KProperty<*>, value: Boolean) =
            if (follow) change(SiteCopy.set(name, value)) else save { putBoolean(name, value) }
    }

    companion object {
        const val WORDS = "customhighlight"
        const val PEOPLE = "highlightnicks"
        const val IGNORED = "ignorenicks"
        const val FAVORITES = "favoriteemotes"

        /** The switches that were kept on the phone up to version 1.5. */
        private val flags = listOf(
            "showtime", "hideflairicons", "ignorementions", "showentireurl", "hidensfw", "hidensfl", "censorbadwords",
            "collapsepolls", "disableanimations", "highlight", "focusmentioned", "autocompletehelper",
        )

        /** What happens to messages from people who get banned or muted. */
        const val REMOVE = 0
        const val FOLD = 1
        const val KEEP = 2

        const val LAST_USED = 0
        const val YOUTUBE = 1
        const val KICK = 2
    }
}
