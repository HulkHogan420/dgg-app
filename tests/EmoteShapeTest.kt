// How big emotes are drawn, from rules like the ones in the site's style sheet.
package local.dgg.app

private var bad = 0
private fun ok(what: String, got: Any, wanted: Any) { println((if (got == wanted) "ok    " else "WRONG ") + what + if (got == wanted) "" else ": $got, not $wanted"); if (got != wanted) bad++ }

fun main() {
    fun height(rule: String, full: Int) = EmoteShape.height(rule, full)
    ok("a usual emote keeps its height", height("height: 10px", 32), 32)
    ok("a huge picture gets the site's height", height("width: 32px; height: 32px;", 500), 32)
    ok("also when the site keeps it in a variable", height("--size: 30px; height: var(--size);", 500), 30)
    ok("a huge picture without a height is limited", height("", 500), 48)
    ok("and with a height that's huge too", height("height: 900px;", 900), 48)
    ok("and with a variable that isn't there", height("height: var(--gone);", 500), 48)
    ok("line-height is something else", height("line-height: 20px;", 500), 48)

    val css = """
.emote.Plain { width: 28px; height: 28px; }
.emote.Moves { width: 320px; height: 32px; animation: go 500ms steps(10) 2; }
.emote.Moves { width: 32px; }
.emote.Plain:hover { width: 99px; }
.fancy .emote.Plain { width: 77px; }
.text > .emote.Inside { width: 40px; }
"""
    val rules = EmoteShape.rules(css)
    ok("finds the emotes in the style sheet", rules.keys, setOf("Plain", "Moves", "Inside"))
    ok("leaves out hovering and special messages", listOf("99px", "77px").any { it in rules["Plain"].orEmpty() }, false)
    val plain = EmoteShape.of(rules["Plain"].orEmpty(), 28, 28)
    ok("a still emote has one frame", listOf(plain.width, plain.strip, plain.frames), listOf<Any>(28, false, 1))
    val moves = EmoteShape.of(rules["Moves"].orEmpty(), 320, 32)
    ok("a moving one is cut into frames", listOf(moves.width, moves.strip, moves.frames), listOf<Any>(32, true, 10))
    ok("and each frame has its time", moves.frameMillis, 50L)

    println(if (bad == 0) "ALL GOOD" else "$bad WRONG"); if (bad > 0) System.exit(1)
}
