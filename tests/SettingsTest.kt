// Saving chat settings to a made-up site: offline, refused, changed elsewhere, switching accounts and more.
package local.dgg.app
import android.content.Context
import android.content.Prefs
import org.json.*
interface Link { fun ask(path: String, post: Boolean, body: String?, done: (Int, String?) -> Unit) }
object Inbox { fun arrayOf(s: String?) = try { s?.let { JSONArray(it) } } catch (e: JSONException) { null }
    fun objectsIn(a: JSONArray) = (0 until a.length()).mapNotNull(a::optJSONObject) }
val START = """[["schemaversion",2],["newthing",{"a":[1,null,"x\/y"]}],["showtime",false],["fontscale","auto"],["maxlines",250],["ignorenicks",["Bob"]],["customhighlight",["pine"]],["favoriteemotes",["LUL"]],["taggednicks",[["old","green"]]],["taggednotes",[["old","hi \"you\""]]]]"""
class World(val context: Context = Context(), var saved: String = START) {
    var nick: String? = null; var getStatus = 200; var postStatus = 200; var getBody: String? = null; var posts = 0
    val queue = ArrayDeque<() -> Unit>(); val timers = ArrayList<() -> Unit>(); val logs = ArrayList<String>()
    val link = object : Link { override fun ask(path: String, post: Boolean, body: String?, done: (Int, String?) -> Unit) {
        check(path == "/api/chat/me/settings"); queue += {
            if (post) { posts++; if (postStatus in 200..299) saved = body!!; done(postStatus, "") } else { check(body == null); done(getStatus, if (getStatus == 0) null else getBody ?: saved) } } } }
    var edits = 0
    val settings: Settings = Settings(context, {}) { edits++ }
    val sync = SettingsSync({ link }, settings, { nick }, { _, f -> timers += f }, { logs += it })
    fun drain() { while (queue.isNotEmpty()) queue.removeFirst()() }
    fun login(n: String?) { nick = n; settings.use(n); sync.run(); drain() }
    fun ticks() { val t = ArrayList(timers); timers.clear(); t.forEach { it() }; drain() }
    fun value(n: String) = JSONArray(saved).let { a -> (0 until a.length()).map(a::getJSONArray).firstOrNull { it.getString(0) == n }?.get(1)?.toString() }
}
private var bad = 0
private fun ok(what: String, yes: Boolean) { println((if (yes) "ok    " else "WRONG ") + what); if (!yes) bad++ }
fun main() {
    World().run { login("Me"); ok("just opening the app saves nothing", posts == 0 && saved == START); ok("site's settings are used", settings.words == listOf("pine") && settings.favorites == listOf("LUL") && settings.tags["old"]?.note == "hi \"you\"")
        settings.setInList(Settings.FAVORITES, "OMEGALUL", true); ok("counts at once", "OMEGALUL" in settings.favorites && edits == 1); sync.run(); drain()
        ok("starred emote reaches the site", value("favoriteemotes") == """["LUL","OMEGALUL"]""" && posts == 1 && settings.waiting.isEmpty())
        val rest = { s: String -> s.replace(Regex("\\[\"favoriteemotes\",\\[.*?]]"), "") }; ok("everything else is untouched", rest(saved) == rest(START))
        settings.setInList(Settings.FAVORITES, "OMEGALUL", false); sync.run(); drain(); ok("taking it back gives the exact original", saved == START)
        settings.showTime = true; settings.setTag("Old", null); settings.setTag("New", Tag("red", "n")); settings.setInList(Settings.IGNORED, "bob", false); sync.run(); drain()
        ok("switch, notes and ignoring", value("showtime") == "true" && value("taggednicks") == """[["new","red"]]""" && value("taggednotes") == """[["new","n"]]""" && value("ignorenicks") == "[]")
        saved = START.replace("\"LUL\"", "\"LUL\",\"FromSite\""); settings.setInList(Settings.FAVORITES, "lul", true); sync.run(); drain(); ok("a change made on the site meanwhile stays; capitals matter", value("favoriteemotes") == """["LUL","FromSite","lul"]""" && "FromSite" in settings.favorites) }
    for ((name, status, body) in listOf(Triple("offline", 0, null), Triple("logged out", 401, "{}"), Triple("server trouble", 500, "[]"), Triple("web page instead", 200, "<html>"), Triple("odd list", 200, "[1,2]"), Triple("object", 200, "{\"a\":1}"))) World().run {
        login("Me"); getStatus = status; getBody = body; settings.hideNsfw = true; sync.run(); drain(); repeat(6) { ticks() }
        ok("$name: nothing is saved, change is kept", posts == 0 && saved == START && settings.waiting.size == 1 && settings.hideNsfw && logs.size == 4 && timers.isEmpty())
        val next = World(context, saved); ok("$name: still there after a restart, then saved", next.run { login("Me"); value("hidensfw") == "true" && settings.waiting.isEmpty() }) }
    World().run { login("Me"); postStatus = 500; settings.censor = true; sync.run(); drain(); ok("refused save is kept", settings.waiting.size == 1 && settings.censor); postStatus = 204; ticks(); ok("and works on the next try", value("censorbadwords") == "true" && settings.waiting.isEmpty()) }
    World().run { login("Me"); getBody = "[]"; settings.censor = true; sync.run(); drain(); ok("suddenly empty: the known settings are put back", value("ignorenicks") == """["Bob"]""" && value("censorbadwords") == "true") }
    World(saved = "[]").run { login("Me"); ok("new account: nothing saved by itself", posts == 0); settings.censor = true; sync.run(); drain(); ok("new account: first change", saved == """[["schemaversion",2],["censorbadwords",true]]""") }
    World().run { login("Me"); settings.showTime = true; sync.run(); queue.removeFirst()(); settings.hideNsfw = true; settings.showTime = false; sync.run(); drain(); ok("changes made while saving all arrive", value("hidensfw") == "true" && value("showtime") == "false" && settings.waiting.isEmpty()) }
    World().run { login("Me"); settings.showTime = true; sync.run(); nick = "Other"; settings.use("Other"); drain(); ok("switching account midway saves nothing to the wrong one", posts == 0 && value("showtime") == "false" && !settings.showTime)
        login("Me"); ok("and it is saved after switching back", value("showtime") == "true") }
    World().run { settings.showTime = true; sync.run(); drain(); ok("logged out: nothing sent", posts == 0); login("Me"); ok("then goes along to the account", value("showtime") == "true") }
    Context().let { c -> c.files["chat"] = Prefs(hashMapOf("hidensfw" to true, "customhighlight" to setOf("banana"), "size" to 1.2f)); c.files["ignored"] = Prefs(hashMapOf("add" to setOf("troll"), "remove" to setOf("bob"))); c.files["tags"] = Prefs(hashMapOf("pal" to "blue good one", "old" to ""))
        World(c).run { login("Me"); ok("changes from version 1.5 go to the site once", value("hidensfw") == "true" && value("customhighlight") == """["pine","banana"]""" && value("ignorenicks") == """["troll"]""" && value("taggednicks") == """[["pal","blue"]]""" && value("taggednotes") == """[["pal","good one"]]""" && settings.size == 1.2f)
            saved = START; val again = World(c, START); again.login("Me"); ok("and only once", again.posts == 0) } }
    World().run { login("Me"); getStatus = 0; sync.run(1); settings.hideNsfw = true; sync.run(); drain(); getStatus = 200; ticks()
        ok("a change made while a failing check runs is saved soon after", value("hidensfw") == "true" && settings.waiting.isEmpty() && timers.isEmpty()) }
    World().run { login("Me"); getStatus = 0; sync.run(1); settings.hideNsfw = true; sync.run(); drain(); repeat(9) { ticks() }; ok("but it doesn't keep trying forever", timers.isEmpty() && settings.waiting.size == 1 && logs.size == 5) }
    println(if (bad == 0) "ALL GOOD" else "$bad WRONG"); if (bad > 0) System.exit(1)
}
