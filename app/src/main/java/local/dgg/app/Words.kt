package local.dgg.app

import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify

/** Finds links, streams and names in what people write. */
object Finder {
    class Found(val start: Int, val end: Int, val token: Token)

    private val link = Regex(
        """(?<![\w@./#-])(#[a-z][a-z-]*/[\w?=/-]+|https?://\w\S*|[a-z0-9-]+(\.[a-z0-9-]+)+(:\d+)?([/?#]\S*)?)""", RegexOption.IGNORE_CASE,
    )
    private val name = Regex("""(@?)(\w{3,20})(?=$|[.?!,'])""")

    /** Links and streams in one [word], without the full stop or brackets around them. */
    fun links(word: String, warn: Boolean): List<Found> {
        if ('.' !in word && '#' !in word && ':' !in word) return emptyList()
        return link.findAll(word).mapNotNull { match ->
            val text = trimmed(match.value)
            val end = match.range.first + text.length
            val token = when {
                text.startsWith("#") -> StreamToken(text)
                text.startsWith("http", true) && "://" in text -> LinkToken(text, text, warn, Streams.hashOf(text))
                // Part of an email address, or not a real ending such as .com.
                word.getOrNull(end) == '@' || !isHost(text.split('/', '?', '#', ':')[0]) -> null
                else -> LinkToken(text, "https://$text", warn, Streams.hashOf("https://$text"))
            }
            token?.let { Found(match.range.first, end, it) }
        }.toList()
    }

    private fun trimmed(link: String): String {
        var end = link.length
        while (end > 1) {
            val open = "([{<".getOrNull(")]}>".indexOf(link[end - 1]))
            val loose = open != null && link.take(end).let { text -> text.count { it == open } < text.count { it == link[end - 1] } }
            if (link[end - 1] !in ".,!?;:'\"*…" && !loose) break
            end--
        }
        return link.take(end)
    }

    /** Android knows the real endings. */
    private fun isHost(host: String): Boolean {
        val text = SpannableString(host.lowercase())
        if (host.substringAfterLast('.').none(Char::isLetter) || !Linkify.addLinks(text, Linkify.WEB_URLS)) return false
        return text.getSpans(0, text.length, URLSpan::class.java).any { text.getSpanStart(it) == 0 && text.getSpanEnd(it) == text.length }
    }

    /** Someone's name at the start of [word]. Without an @ it must be someone in chat. */
    fun name(word: String, people: Map<String, String>): NameToken? {
        val (at, nick) = name.matchAt(word, 0)?.destructured ?: return null
        val real = people[nick.lowercase()]
        if (at.isEmpty() && (real == null || nick.lowercase() in common)) return null
        // Some names are ordinary words too, so only a sure one stands out.
        return NameToken(at + nick, real ?: nick, at.isNotEmpty() || nick == real && nick.any { !it.isLowerCase() })
    }

    private val common = (
        "the and you that was for are with his they this have from one had but not what all were when your can said there use each which " +
            "she how their will other about out many then them these some her would make like him into time has look two more write see " +
            "number way could people than first been call who its now find long down day did get come made may part over new sound take only " +
            "little work know place year live back give most very after thing our just name good sentence man think say great where help " +
            "through much before line right too mean old any same tell boy follow came want show also around form three small set put end " +
            "does another well large must big even such because turn here why ask went men read need land different home move try kind hand " +
            "again change off play spell air away animal house point page letter mother answer found still learn should yes lol why hello " +
            "stream chat destiny really never always real true based god guy guys bro dude shit fuck nice bad best"
        ).split(' ').toSet()
}
