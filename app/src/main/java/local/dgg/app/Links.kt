package local.dgg.app

import android.net.Uri

/**
 * Sorts addresses into kinds. The site's domain is written down only here (and in the helper's
 * manifest). Login, payment and video sites are deliberately not listed, so new ones just work.
 */
object Links {
    const val DOMAIN = "destiny.gg"
    const val ROOT = "https://www.$DOMAIN/"
    const val HOME = "${ROOT}bigscreen"
    const val LOGIN = "${ROOT}login"

    /** Lists of emotes and badges. New ones appear in these by themselves. */
    const val EMOTES = "https://r2cdn.$DOMAIN/emotes/emotes"
    const val FLAIRS = "https://r2cdn.$DOMAIN/flairs/flairs"
    const val LIVE_STATUS = "${ROOT}api/info/stream"
    /** The newest version of this app: what to ask, and the page to get it from. */
    const val NEWEST = "https://api.github.com/repos/HulkHogan420/dgg-app/releases/latest"
    const val DOWNLOAD = "https://github.com/HulkHogan420/dgg-app/releases/latest"
    const val SCRIPT_SEARCH = "https://greasyfork.org/en/scripts/by-site/$DOMAIN"

    enum class Kind { SITE, OUTSIDE, SCRIPT, OTHER_APP, BLOCKED }

    private val internalSchemes = setOf("moz-extension", "about", "blob", "data", "javascript")
    private val appSchemes = setOf("mailto", "tel", "sms")

    fun kindOf(url: String): Kind {
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase() ?: return Kind.BLOCKED
        return when {
            scheme in internalSchemes -> Kind.SITE
            scheme in appSchemes -> Kind.OTHER_APP
            // Blocks discord:// and intent:// so a login can't jump out to another app.
            scheme != "https" && scheme != "http" -> Kind.BLOCKED
            uri.path.orEmpty().endsWith(".user.js") -> Kind.SCRIPT
            isSite(uri.host) -> Kind.SITE
            else -> Kind.OUTSIDE
        }
    }

    /** True for the site and all of its subdomains, such as the store and wiki. */
    fun isSite(host: String?): Boolean {
        val name = host?.lowercase() ?: return false
        return name == DOMAIN || name.endsWith(".$DOMAIN")
    }

    /** Host and path only, safe to log. */
    fun safe(url: String?): String {
        val uri = Uri.parse(url ?: return "none")
        return "${uri.scheme}://${uri.host.orEmpty()}${uri.path.orEmpty()}".take(120)
    }
}
