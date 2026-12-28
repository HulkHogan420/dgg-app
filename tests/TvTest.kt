package local.dgg.app

import kotlin.system.exitProcess

private var bad = 0
private fun check(good: Boolean, what: String) {
    println((if (good) "ok    " else "BAD   ") + what)
    if (!good) bad++
}

private fun trouble(work: () -> Unit) = try { work(); null } catch (e: Tv.Trouble) { e.message }

/** Give it the address and code from a real DGG to also try that one. */
fun main(args: Array<String>) {
    check(Tv.target("") == ("kick" to "destiny") && Tv.target("#twitch/some_one") == ("twitch" to "some_one"), "streams the PS5 can play")
    check(Tv.target("#youtube-live/a-B_c1") == ("youtube" to "a-B_c1") && Tv.target("#youtube/abc?t=5s") == ("youtube" to "abc"), "YouTube by either name")
    check(listOf("#rumble/x", "#twitch-vod/1", "#kick-vod/a/b", "#kick/", "#kick/a/b", "kick", "#kick/a b").all { Tv.target(it) == null }, "and nothing else")
    check(Tv.address(" 192.168.1.20 ") == "192.168.1.20" && Tv.address("http://10.0.0.5:8420/") == "10.0.0.5" && Tv.address("172.20.0.9") == "172.20.0.9", "addresses at home")
    check(listOf("", "8.8.8.8", "ps5", "example.com", "192.168.1", "192.168.1.300", "172.32.0.1", "192.168.1.20.evil.com", "99999999999.1.1.1").all { Tv.address(it) == null }, "and nowhere else")
    check(trouble { Tv.play("8.8.8.8", "x", "kick", "destiny") } == "That isn't an address in your home.", "the secret stays at home")
    if (args.size == 2) {
        val (at, code) = args
        check(trouble { Tv.connect(at, if (code == "000000") "000001" else "000000") }?.contains("not the code") == true, "a wrong code is refused")
        val secret = Tv.connect(at, code.take(3) + " " + code.drop(3))
        check(secret.length == 32, "the right one connects")
        check(trouble { Tv.play(at, secret.reversed() + "a", "kick", "destiny") }?.contains("doesn't know") == true, "a wrong secret does nothing")
        check(trouble { Tv.play(at, secret, "twitch", "someone") } == null, "a stream is sent")
        check(trouble { Tv.play(at, secret, "rumble", "x") }?.contains("can't play") == true, "it says what it can't play")
    }
    println(if (bad == 0) "ALL GOOD" else "$bad BAD")
    if (bad > 0) exitProcess(1)
}
