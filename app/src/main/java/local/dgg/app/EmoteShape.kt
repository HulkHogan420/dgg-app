package local.dgg.app

import kotlin.math.roundToInt

/** How the site's style sheet shows an emote's picture. */
class EmoteShape(val width: Int, val strip: Boolean, val frames: Int, val frameMillis: Long, val rest: Int) {
    companion object {
        private val rule = Regex("""\.emote\.([\w-]+)\s*\{([^}]*)\}""")
        private val stepCount = Regex("""steps\((\d{1,4})""")
        private val widths = Regex("""(?:^|[;\s])width:\s*([\d.]{1,8})px""")
        private val times = Regex("""animation:[^;]*?([\d.]+)(ms|s)\b(?:\s*\*\s*(\d{1,3}))?""")
        private val places = Regex("""background-position:\s*(?:calc\()?(-?[\d.]{1,8})px(?:\s*\*\s*(-?\d{1,4}))?""")

        private val heights = Regex("""(?:^|[;\s])height:\s*(?:([\d.]{1,8})px|var\((--[\w-]+)\))""")

        /** No emote gets taller than this. Usual ones are about 32. */
        private const val TALLEST = 48

        /** Every chat message is inside ".text", so rules that start there count too. */
        private const val MESSAGE = ".text > "

        /** Only the resting look counts, not what happens on hover or in special messages. */
        fun rules(css: String): Map<String, String> {
            val rules = HashMap<String, String>()
            rule.findAll(css).forEach { match ->
                val name = match.range.first
                val at = if (css.startsWith(MESSAGE, name - MESSAGE.length)) name - MESSAGE.length else name
                val alone = css.substring(css.lastIndexOf('\n', at) + 1, at).isBlank()
                var before = at
                while (before > 0 && css[before - 1].isWhitespace()) before--
                val afterRule = before > 0 && css[before - 1] == '}'
                if (alone || afterRule) rules.merge(match.groupValues[1], match.groupValues[2]) { a, b -> "$a;$b" }
            }
            return rules
        }

        /** Some pictures are far bigger than the site shows them. Then the style sheet has the real size. */
        fun height(rule: String, full: Int): Int {
            if (full <= TALLEST) return full
            val last = heights.findAll(rule).lastOrNull()?.groupValues ?: return TALLEST
            val pixels = last[1].ifEmpty { Regex(Regex.escape(last[2]) + """:\s*([\d.]{1,8})px""").findAll(rule).lastOrNull()?.groupValues?.get(1).orEmpty() }
            return (pixels.toFloatOrNull()?.roundToInt() ?: TALLEST).coerceIn(16, TALLEST)
        }

        fun of(rule: String, fullWidth: Int, height: Int): EmoteShape {
            val steps = (stepCount.findAll(rule).maxOfOrNull { it.groupValues[1].toInt() } ?: 1).coerceAtLeast(1)
            val shown = widths.findAll(rule).lastOrNull()?.groupValues?.get(1)?.toFloatOrNull()?.roundToInt() ?: 0
            // The first rule gives the whole strip's size, a later one the size of a single frame.
            // Without an animation the frames are other versions of the emote, and only one is shown.
            val strip = shown > 0 && shown * 2 <= fullWidth
            val width = if (strip) shown else fullWidth.coerceAtMost(height * 5)
            val count = if (strip) fullWidth / width else 1
            val time = times.find(rule)?.groupValues
            val millis = if (time == null) 1000f else
                (time[1].toFloatOrNull() ?: 1f) * (if (time[2] == "ms") 1 else 1000) * (time[3].toIntOrNull() ?: 1)
            // Where the strip sits once the animation is over.
            val last = places.findAll(rule).lastOrNull()?.groupValues
            val offset = if (last == null) 0f else -(last[1].toFloatOrNull() ?: 0f) * (last[2].toIntOrNull() ?: 1)
            val rest = if (rule.contains("forwards")) minOf(steps, count - 1) else Math.floorMod((offset / width).roundToInt(), count)
            return EmoteShape(width, strip, minOf(steps, count), (millis / steps).toLong().coerceAtLeast(16), rest)
        }
    }
}
