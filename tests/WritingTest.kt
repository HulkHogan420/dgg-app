// Putting emotes and names into a message at the cursor, and whispers that arrive while a conversation loads.
package local.dgg.app

private var bad = 0
private fun ok(what: String, got: Any?, wanted: Any?) { println((if (got == wanted) "ok    " else "WRONG ") + what + if (got == wanted) "" else ": $got, not $wanted"); if (got != wanted) bad++ }

fun main() {
    ok("an emote in an empty message", Drafts.insert("", 0, 0, "LUL"), "LUL " to 4)
    ok("at the end", Drafts.insert("hi", 2, 2, "LUL"), "hi LUL " to 7)
    ok("at the end, after a space", Drafts.insert("hi ", 3, 3, "LUL"), "hi LUL " to 7)
    ok("between two words, before the space", Drafts.insert("hi there", 2, 2, "LUL"), "hi LUL there" to 7)
    ok("between two words, after the space", Drafts.insert("hi there", 3, 3, "LUL"), "hi LUL there" to 7)
    ok("at the start", Drafts.insert("hi", 0, 0, "LUL"), "LUL hi" to 4)
    ok("inside a word it still stands alone", Drafts.insert("abcd", 2, 2, "LUL"), "ab LUL cd" to 7)
    ok("replaces what is selected, in either direction", listOf(Drafts.insert("a bad b", 2, 5, "LUL"), Drafts.insert("a bad b", 5, 2, "LUL")), List(2) { "a LUL b" to 6 })
    ok("a cursor beyond the text is the end", Drafts.insert("hi", 99, 99, "LUL"), "hi LUL " to 7)

    ok("the word at the cursor, not the last one", Drafts.word("say OME now", 7), "OME")
    ok("none in the middle of a word", Drafts.word("say OME now", 5), "")
    ok("none after a space", Drafts.word("say ", 4), "")
    ok("finishes that word and leaves the rest", Drafts.finish("say OME now", 7, "OMEGALUL"), "say OMEGALUL now" to 13)
    ok("finishes the last word", Drafts.finish("say OME", 7, "OMEGALUL"), "say OMEGALUL " to 13)

    val cursor = Cursor()
    ok("nothing was touched yet, so an emote goes to the end", cursor.insert("hi", "LUL"), "hi LUL ")
    ok("and the cursor behind it", cursor.after("hi LUL "), 7)
    cursor.from = 0; cursor.to = 0
    val first = cursor.insert("hi", "A").also { cursor.after(it) }
    ok("two emotes in a row keep their order", cursor.insert(first, "B").also { cursor.after(it) }, "A B hi")
    ok("other changes put the cursor at the end", cursor.after("something else"), 14)

    var key = 0L
    fun said(text: String, time: Long, me: Boolean = false, failed: Boolean = false) = Whisper(key++, me, text, time, emptyList(), failed)
    val old = said("old", 1_000)
    val since = key
    val new = said("new", 500_000)
    val mine = said("mine", 501_000, me = true)
    ok("whispers from during the loading stay", arrivals(listOf(old, new, mine), listOf(said("old", 1_000)), since), listOf(new, mine))
    ok("but not twice", arrivals(listOf(old, new, mine), listOf(said("old", 1_000), said("new", 500_400), said("mine", 499_000, me = true)), since), emptyList<Whisper>())
    val again = said("new", 502_000)
    ok("the same words said twice stay two", arrivals(listOf(old, new, again), listOf(said("new", 500_000)), since).size, 1)
    ok("an older one with the same words doesn't hide it", arrivals(listOf(old, new), listOf(said("new", 1_000)), since), listOf(new))
    val refused = said("no", 503_000, me = true, failed = true)
    ok("a refused one stays", arrivals(listOf(refused), listOf(said("no", 503_000, me = true)), since), listOf(refused))
    println(if (bad == 0) "ALL GOOD" else "$bad WRONG")
    if (bad > 0) kotlin.system.exitProcess(1)
}
