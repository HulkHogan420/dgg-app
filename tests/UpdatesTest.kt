// Which version is newer, odd answers from GitHub, and announcing each version only once. Uses made-up answers.
package local.dgg.app

import android.content.Context

private var bad = 0
private fun ok(what: String, got: Any?, wanted: Any?) { println((if (got == wanted) "ok    " else "WRONG ") + what + if (got == wanted) "" else ": $got, not $wanted"); if (got != wanted) bad++ }

fun main() {
    ok("1.10 comes after 1.9", Updates.later("1.10", "1.9"), true)
    ok("also with more or fewer parts", Updates.later("2", "1.99") && Updates.later("1.13.1", "1.13"), true)
    ok("the same or an older one isn't newer", listOf("1.13", "1.13.0", "1.12").any { Updates.later(it, "1.13") }, false)
    ok("nor is something odd", listOf("", "1.x", "1.15.", "1.2.3.4.5", "99999999999").any { Updates.later(it, "1.0") }, false)
    ok("reads GitHub's answer", Updates.read("""{"tag_name":"v1.15"}"""), "1.15")
    ok("an answer without a version", Updates.read("""{"message":"rate limit"}"""), null)
    ok("or with an odd one", Updates.read("""{"tag_name":"beta"}"""), null)

    val phone = Context()
    var answer: () -> String = { """{"tag_name":"v1.14"}""" }
    var asked = 0
    val day = 24 * 60 * 60 * 1000L
    /** Opens the app at [now] and waits for the answer, if it asks. */
    fun open(own: String, now: Long, wait: Boolean = true): Updates {
        val done = java.util.concurrent.Semaphore(0)
        val updates = Updates(phone, own, { asked++; answer() }) { it(); done.release() }
        updates.check(now)
        if (wait) done.acquire()
        return updates
    }
    val first = open("1.13", 10 * day)
    ok("a newer version is announced", first.untold, "1.14")
    first.close()
    ok("once, while the You tab goes on saying it", first.untold to first.newer, null to "1.14")
    val second = open("1.13", 10 * day + 1000, wait = false)
    ok("the same after opening the app again, without asking again", Triple(second.untold, second.newer, asked), Triple(null, "1.14", 1))
    ok("nothing once it is installed", open("1.14", 10 * day + 2000, wait = false).newer, null)
    answer = { error("offline") }
    ok("no connection changes nothing", open("1.13", 12 * day).newer, "1.14")
    answer = { "<html>" }
    ok("nor does a broken answer", open("1.13", 12 * day).newer, "1.14")
    answer = { """{"tag_name":"v1.15"}""" }
    ok("the next version is announced again", open("1.13", 12 * day).untold, "1.15")
    val before = asked
    open("1.13", 5 * day)
    ok("a clock that was set back doesn't stop it", asked, before + 1)
    println(if (bad == 0) "ALL GOOD" else "$bad WRONG")
    if (bad > 0) kotlin.system.exitProcess(1)
}
