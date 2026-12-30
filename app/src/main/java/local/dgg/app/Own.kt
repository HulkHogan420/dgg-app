package local.dgg.app

// Two small decisions without anything of Android in them, so they can be tested on a computer.

/** Destiny's own stream, which can be on several platforms at once. [live] has its name on each he is live on now. */
class Own(val live: Map<String, String> = emptyMap()) {
    private val places = live.map { (platform, id) -> "$platform/$id".lowercase() } + "kick/destiny"

    /** What someone watches, such as kick/name. Destiny's stream is the same one wherever they watch it. */
    fun place(watching: String?) = if (watching in places) DESTINY else watching

    /** Where to find it outside the app: on [wanted] if he is live there, or else where he is. */
    fun hash(wanted: String?): String {
        val platform = wanted?.takeIf(live::containsKey) ?: "kick".takeIf { it in live || live.isEmpty() } ?: live.keys.first()
        return "#$platform/${live[platform] ?: "destiny"}"
    }

    companion object {
        const val DESTINY = "destiny"
    }
}

/**
 * How long to wait before loading the page again after it failed [times] times in a row: 10 seconds at first, then longer.
 * In the background no one is waiting for it, so there it may get longer still.
 */
fun retryAfter(times: Int, onScreen: Boolean): Long =
    (10_000L shl (times - 1).coerceIn(0, 10)).coerceAtMost(if (onScreen) 60_000 else 300_000)
