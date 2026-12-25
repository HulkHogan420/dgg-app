package local.dgg.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import kotlin.reflect.KProperty

/**
 * Chat settings. Each one follows your setting on the site until you change it here. Changes stay
 * on this phone and are never sent to the site. Names match the site's own.
 */
class Settings(context: Context, private val changed: () -> Unit) {
    private val prefs = context.getSharedPreferences("chat", Context.MODE_PRIVATE)
    private var site by mutableStateOf<Map<String, Any?>>(emptyMap())

    /** Goes up with every change, so the screens redraw. */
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

    /** Words and people whose messages stand out. */
    var words by Texts("customhighlight")
    var people by Texts("highlightnicks")

    // These work differently from the site, so they don't follow it.
    var whispersInChat by Flag("whispersInChat", true, follow = false)
    var removed: Int
        get() = version.let { prefs.getInt("removed", FOLD) }
        set(value) = save { putInt("removed", value) }
    var size: Float
        get() = version.let { prefs.getFloat("size", 1f) }
        set(value) = save { putFloat("size", value) }

    val changedHere: Boolean get() = version.let { prefs.all.isNotEmpty() }

    fun followSite() = save { clear() }

    /** Takes the site's list of [name, value] pairs. */
    fun fromSite(list: JSONArray?) {
        val found = HashMap<String, Any?>()
        if (list != null) for (i in 0 until list.length()) list.optJSONArray(i)?.let { found[it.optString(0)] = it.opt(1) }
        site = found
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
        operator fun getValue(owner: Any, property: KProperty<*>): Boolean = version.let {
            if (prefs.contains(name)) prefs.getBoolean(name, normal)
            else (if (follow) site[name] as? Boolean else null) ?: normal
        }

        operator fun setValue(owner: Any, property: KProperty<*>, value: Boolean) = save { putBoolean(name, value) }
    }

    private inner class Texts(val name: String) {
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
