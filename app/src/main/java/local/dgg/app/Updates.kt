package local.dgg.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * Finds out about newer versions of the app, about once a day while it is open. It only tells: nothing is ever
 * downloaded or installed by itself. [own] is the version this is, such as "1.13". [ask] gets GitHub's answer, away
 * from the main thread, and [main] does something back on it.
 */
class Updates(context: Context, private val own: String, private val ask: () -> String, private val main: (() -> Unit) -> Unit) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private var newest by mutableStateOf(prefs.getString("newest", null).orEmpty())
    private var closed by mutableStateOf(prefs.getString("closed", null).orEmpty())
    private var asking = false

    /** The newest version, if it is newer than this one. */
    val newer get() = newest.takeIf { later(it, own) }

    /** The same, until [close] was called for it. */
    val untold get() = newer?.takeIf { it != closed }

    fun close() {
        closed = newest
        prefs.edit().putString("closed", closed).apply()
    }

    fun check(now: Long = System.currentTimeMillis()) {
        // A time that is still to come means the clock was changed.
        val last = prefs.getString("asked", null)?.toLongOrNull() ?: 0
        if (asking || now - last in 0 until DAY) return
        asking = true
        Thread {
            val found = runCatching { read(ask()) }.getOrNull()
            main {
                asking = false
                if (found != null) {
                    newest = found
                    prefs.edit().putString("asked", now.toString()).putString("newest", found).apply()
                }
            }
        }.start()
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        private val version = Regex("""\d{1,5}(\.\d{1,5}){0,3}""")

        /** The version in GitHub's answer, or null if it isn't an ordinary version number. */
        fun read(json: String): String? = JSONObject(json).optString("tag_name").removePrefix("v").takeIf(version::matches)

        /** Whether [a] is newer than [b]. Part by part, as 1.10 comes after 1.9. */
        fun later(a: String, b: String): Boolean {
            if (!version.matches(a) || !version.matches(b)) return false
            fun parts(text: String) = text.split('.').map(String::toInt).let { it + List(4 - it.size) { 0 } }
            return parts(a).zip(parts(b)).firstOrNull { it.first != it.second }?.let { it.first > it.second } ?: false
        }
    }
}
