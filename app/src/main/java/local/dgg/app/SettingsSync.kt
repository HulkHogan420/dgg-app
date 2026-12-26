package local.dgg.app

import org.json.JSONArray

/**
 * Keeps [settings] the same as on the site. The site only takes the whole list, so it is always asked for
 * first, and only what was changed here is changed in it.
 */
class SettingsSync(
    private val link: () -> Link, private val settings: Settings, private val nick: () -> String?,
    private val later: (Long, () -> Unit) -> Unit, private val log: (String) -> Unit,
) {
    /** One request at a time, so an older answer can never undo a newer change. */
    private var asking = false
    private var again = false

    /** Looks for changes made on the site, and saves the ones made here. */
    fun run(tries: Int = 4) {
        val who = nick() ?: return
        if (asking) {
            again = true
            return
        }
        asking = true
        again = false
        link().ask(ADDRESS, false, null) { status, body ->
            val fresh = if (status == 200) SiteCopy.read(body) else null
            when {
                nick() != who -> finish(true)
                fresh == null -> retry(tries, "load your chat settings from")
                else -> save(who, tries, fresh)
            }
        }
    }

    private fun save(who: String, tries: Int, fresh: JSONArray) {
        // Empty right after it had settings means something went wrong there, so keep what we know.
        val list = if (fresh.length() == 0) settings.copy ?: fresh else fresh
        settings.fromSite(list)
        val changes = settings.waiting
        if (changes.isEmpty()) return finish(false)
        val new = SiteCopy.with(if (list.length() == 0) SiteCopy.empty() else list, changes)
        if (new.toString() == fresh.toString()) {
            settings.fromSite(new, changes)
            return finish(false)
        }
        link().ask(ADDRESS, true, new.toString()) { status, _ ->
            when {
                nick() != who -> finish(true)
                status !in 200..299 -> retry(tries, "save your chat settings to")
                else -> {
                    settings.fromSite(new, changes)
                    finish(false)
                }
            }
        }
    }

    /** Goes round once more if something was asked for in the meantime. */
    private fun finish(more: Boolean) {
        asking = false
        if (more || again) run()
    }

    /** Nothing is lost if it never works: the changes stay on the phone until the next time. */
    private fun retry(tries: Int, what: String) {
        asking = false
        log("Couldn't $what the site")
        // Something changed in the meantime, so that deserves tries of its own.
        val left = if (again) 4 else tries - 1
        again = false
        if (left > 0) later(10_000) { run(left) }
    }

    private companion object {
        const val ADDRESS = "/api/chat/me/settings"
    }
}
