package local.dgg.app

/** Run with tests/run.sh. */
fun main() {
    var wrong = 0
    fun check(what: String, good: Boolean) {
        println((if (good) "ok     " else "WRONG  ") + what)
        if (!good) wrong++
    }
    val both = Own(linkedMapOf("youtube" to "FXZDaZ0FFGU", "kick" to "destiny"))
    check("Kick and YouTube are the same stream", both.place("youtube/fxzdaz0ffgu") == both.place("kick/destiny"))
    check("another stream is another", both.place("kick/drt0") == "kick/drt0")
    check("an older video of his isn't his stream", both.place("youtube/2do_fi6otwa") == "youtube/2do_fi6otwa")
    check("watching nothing stays nothing", both.place(null) == null)
    check("on Kick also before the list is here", Own().place("kick/destiny") == Own.DESTINY)
    check("the link follows the choice", both.hash("youtube") == "#youtube/FXZDaZ0FFGU" && both.hash("kick") == "#kick/destiny")
    check("no choice means Kick", both.hash(null) == "#kick/destiny")
    check("not live on the chosen one", Own(mapOf("youtube" to "abc")).hash("kick") == "#youtube/abc")
    check("offline", Own().hash("youtube") == "#kick/destiny")
    check("tries soon at first", retryAfter(1, true) == 10_000L && retryAfter(1, false) == 10_000L)
    check("then waits longer", (1..5).map { retryAfter(it, false) } == listOf(10_000L, 20_000L, 40_000L, 80_000L, 160_000L))
    check("never too long", retryAfter(99, true) == 60_000L && retryAfter(99, false) == 300_000L)
    println(if (wrong == 0) "ALL GOOD" else "$wrong WRONG")
    if (wrong > 0) kotlin.system.exitProcess(1)
}
