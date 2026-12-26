package local.dgg.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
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
 * Chat settings. Each one follows your setting on the site until you change it here. Changes stay
 * on this phone and are never sent to the site. Names match the site's own.
 */
class Settings(context: Context, private val changed: () -> Unit) {
    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
    private var site by mutableStateOf<Map<String, Any?>>(emptyMap())

    /** Notes written here. Kept apart from the settings, so "use my settings from the site" doesn't erase them. */
    private val tagPrefs = context.getSharedPreferences("tags", Context.MODE_PRIVATE)

    /** By lower case name. */
    var tags by mutableStateOf(readTags())
        private set

    private fun readTags(): Map<String, Tag> {
        fun pairs(name: String) = (site[name] as? JSONArray)?.let { all ->
            (0 until all.length()).mapNotNull(all::optJSONArray).associate { it.optString(0).lowercase() to it.optString(1) }
        }.orEmpty()
        val notes = pairs("taggednotes")
        val found = pairs("taggednicks").mapValuesTo(sortedMapOf()) { (nick, color) -> Tag(color, notes[nick].orEmpty()) }
        for ((nick, value) in tagPrefs.all) {
            val text = value as? String ?: continue
            // Empty means removed here, though the site still has it.
            if (text.isEmpty()) found.remove(nick) else found[nick] = Tag(text.substringBefore(' '), text.substringAfter(' ', ""))
        }
        return found
    }

    fun setTag(nick: String, tag: Tag?) {
        tagPrefs.edit().putString(nick.lowercase(), if (tag == null) "" else "${tag.color} ${tag.note}").apply()
        tags = readTags()
    }

    /** Goes up with every change, so the screens redraw. */
    private var version by mutableIntStateOf(0)

    /** The names of the settings that follow the site. */
    private val fromSite = ArrayList<String>()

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

    /** Words and people whose messages stand out. */
    var words by Texts("customhighlight")
    var people by Texts("highlightnicks")

    // These work differently from the site, so they don't follow it.
    var whispersInChat by Flag("whispersInChat", true, follow = false)
    var alwaysMoving by Flag("alwaysMoving", false, follow = false)
    var chatLeft by Flag("chatLeft", false, follow = false)
    var popups by Flag("popups", true, follow = false)
    var titleStays by Flag("titleStays", false, follow = false)

    /** Beside the video: 0 is narrow, 1 normal, 2 wide. */
    var width: Int
        get() = version.let { prefs.getInt("width", 1) }
        set(value) = save { putInt("width", value) }
    var removed: Int
        get() = version.let { prefs.getInt("removed", FOLD) }
        set(value) = save { putInt("removed", value) }
    var size: Float
        get() = version.let { prefs.getFloat("size", 1f) }
        set(value) = save { putFloat("size", value) }

    val changedHere: Boolean get() = version.let { fromSite.any(prefs::contains) }

    /** Leaves alone what the site has no setting for, such as the chat size. */
    fun followSite() = save { fromSite.forEach(::remove) }

    /** Takes the site's list of [name, value] pairs. */
    fun fromSite(list: JSONArray?) {
        val found = HashMap<String, Any?>()
        if (list != null) for (i in 0 until list.length()) list.optJSONArray(i)?.let { found[it.optString(0)] = it.opt(1) }
        site = found
        tags = readTags()
        changed()
    }

    fun siteTexts(name: String) = (site[name] as? JSONArray)
        ?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty().filter(String::isNotBlank)

    private fun save(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        version++
        changed()
    }

    private inner class Flag(val name: String, val normal: Boolean, val follow: Boolean = true) {
        init {
            if (follow) fromSite += name
        }

        operator fun getValue(owner: Any, property: KProperty<*>): Boolean = version.let {
            if (prefs.contains(name)) prefs.getBoolean(name, normal)
            else (if (follow) site[name] as? Boolean else null) ?: normal
        }

        operator fun setValue(owner: Any, property: KProperty<*>, value: Boolean) = save { putBoolean(name, value) }
    }

    private inner class Texts(val name: String) {
        init {
            fromSite += name
        }

        operator fun getValue(owner: Any, property: KProperty<*>): List<String> =
            version.let { prefs.getStringSet(name, null)?.sorted() ?: siteTexts(name) }

        operator fun setValue(owner: Any, property: KProperty<*>, value: List<String>) = save { putStringSet(name, value.toSet()) }
    }

    companion object {
        /** What happens to messages from people who get banned or muted. */
        const val REMOVE = 0
        const val FOLD = 1
        const val KEEP = 2
    }
}
