package local.dgg.app

/** Changes to what someone is writing, at the place where the cursor is. */
object Drafts {
    /** Puts [name] in place of what is selected, with the spaces chat needs around it. Gives the new text and where the cursor goes. */
    fun insert(text: String, from: Int, to: Int, name: String): Pair<String, Int> {
        val start = minOf(from, to).coerceIn(0, text.length)
        val before = text.substring(0, start)
        val after = text.substring(maxOf(from, to).coerceIn(0, text.length))
        val lead = before + (if (before.isEmpty() || before.endsWith(' ')) "" else " ") + name + " "
        return lead + after.removePrefix(" ") to lead.length
    }

    /** The word that ends at the cursor. Empty in the middle of one, as finishing it there would break it in two. */
    fun word(text: String, cursor: Int): String {
        val at = cursor.coerceIn(0, text.length)
        return if (at < text.length && text[at] != ' ') "" else text.substring(0, at).substringAfterLast(' ')
    }

    /** Puts [name] in place of the word that ends at the cursor. */
    fun finish(text: String, cursor: Int, name: String): Pair<String, Int> {
        val at = cursor.coerceIn(0, text.length)
        return insert(text, at - word(text, at).length, at, name)
    }
}

/** Where the cursor is in a message, for things outside its box, such as the list of emotes. */
class Cursor {
    var from = Int.MAX_VALUE
    var to = Int.MAX_VALUE

    /** Puts [name] there and moves the cursor behind it. */
    fun insert(text: String, name: String): String {
        val (new, at) = Drafts.insert(text, from, to, name)
        moveTo(at)
        moved = true
        return new
    }

    fun moveTo(at: Int) {
        from = at
        to = at
    }

    private var moved = false

    /** Where it goes when the text was changed from outside: behind what was put in, or else to the end. */
    fun after(text: String): Int {
        if (!moved) moveTo(text.length)
        moved = false
        return from.coerceIn(0, text.length)
    }
}
