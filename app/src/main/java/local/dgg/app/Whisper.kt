package local.dgg.app

// One whisper, and putting those that chat brought together with those the site has.

data class Whisper(val key: Long, val fromMe: Boolean, val text: String, val time: Long, val tokens: List<Token>, val failed: Boolean = false)

/** Two copies of one whisper can have slightly different times: the site's, chat's or this phone's. */
private const val APART = 120_000L

/**
 * The whispers in [here] that came in or were sent while the site was still answering, so [loaded] lacks them.
 * [since] is the key that the first of those could have.
 */
fun arrivals(here: List<Whisper>, loaded: List<Whisper>, since: Long): List<Whisper> {
    // Each one that was loaded accounts for one of them, so the same words said twice stay two.
    val left = loaded.toMutableList()
    return here.filter { it.key >= since }.asReversed().filter { new ->
        val i = if (new.failed) -1 else left.indexOfLast { it.fromMe == new.fromMe && it.text == new.text && kotlin.math.abs(it.time - new.time) < APART }
        if (i >= 0) left.removeAt(i)
        i < 0
    }.asReversed()
}
