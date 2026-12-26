package local.dgg.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import org.json.JSONArray
import org.json.JSONObject

/** Plays made-up events. From the first one on, nothing the app sends reaches the site until it restarts. */
class Demo : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val home = (context.applicationContext as App).home?.get() ?: return
        if (home.link !is Fake) home.link = Fake(home)
        play(home, intent.getStringExtra("do").orEmpty())
    }

    private fun play(home: HomeActivity, what: String) {
        val now = System.currentTimeMillis()
        val me = home.chat.me?.nick ?: "DemoMe"
        fun user(nick: String) = JSONObject().put("nick", nick).put("id", 5).put("features", JSONArray().put("subscriber").put("flair13"))
        fun say(nick: String, text: String, at: Long = now) = home.chat.handle("MSG", user(nick).put("data", text).put("timestamp", at).toString())
        fun send(event: String, vararg parts: Pair<String, Any?>) {
            val json = JSONObject().put("timestamp", now).put("uuid", "${System.nanoTime()}")
            parts.forEach { json.put(it.first, it.second) }
            home.chat.handle(event, json.toString())
        }
        val until = "expirationTimestamp" to now + 60_000
        when (what) {
            "mod" -> {
                say("DemoRude", "something rude"); say("DemoRude", "and another"); say("DemoNice", "hello $me how are you")
                send("MUTE", "nick" to "Bot", "data" to "DemoRude", "duration" to 600)
                send("BAN", "nick" to "DemoMod", "data" to "DemoRude")
                send("UNBAN", "nick" to "System", "data" to "DemoRude")
                send("DEATH", "nick" to "DemoSad", "data" to "has died", "duration" to 10)
                send("SUBONLY", "nick" to "DemoMod", "data" to "on")
                send("BROADCAST", "user" to JSONObject().put("nick", "System"), "data" to "Stream starts soon OMEGALUL")
            }
            "money" -> {
                send("DONATION", "user" to user("DemoRich"), "amount" to 12345, "data" to "take my money OMEGALUL", until)
                send("DONATION", "user" to user("DemoSmall"), "amount" to 300, "data" to "", until)
                send("SUBSCRIPTION", "user" to user("DemoSub"), "tier" to 4, "tierLabel" to "Tier IV", "streak" to 7, "amount" to 9, "data" to "love it", until)
                send("GIFTSUB", "user" to user("DemoKind"), "recipient" to user("DemoLucky"), "tier" to 1, "tierLabel" to "Tier I", "fromMassGift" to false, "data" to "", until)
                send("MASSGIFT", "user" to user("DemoSanta"), "quantity" to 3, "tier" to 2, "tierLabel" to "Tier II", "data" to "", until)
                for (n in listOf("Ann", "Bob", "Cat")) {
                    send("GIFTSUB", "user" to user("DemoSanta"), "recipient" to user("Demo$n"), "tier" to 2, "tierLabel" to "Tier II", "fromMassGift" to true, "data" to "", until)
                }
            }
            "poll", "hidden" -> send(
                "POLLSTART", "question" to "Is this poll working?", "options" to JSONArray(listOf("Yes", "No", "Ask again later")),
                "nick" to "DemoMod", "canvote" to true, "myvote" to 0, "weighted" to false, "hidden" to (what == "hidden"),
                "start" to "2026-01-01T00:00:00.000Z", "now" to "2026-01-01T00:00:10.000Z", "time" to 60_000,
                "totals" to JSONArray(listOf(6, 3, 1)), "totalvotes" to 10,
            )
            "votes" -> { send("VOTECAST", "vote" to 2, "quantity" to 4); send("VOTECAST", "vote" to 1, "quantity" to 1) }
            "pollend" -> send("POLLSTOP", "totals" to JSONArray(listOf(8, 7, 1)), "totalvotes" to 16)
            "whisper" -> send("PRIVMSG", "nick" to "DemoPal", "data" to "psst, this is a test OMEGALUL", "messageid" to 1)
            "inbox" -> { home.inbox.connected(me); home.inbox.load() }
            "refuse" -> home.chat.handle("ERR", """{"description":"privmsgbanned"}""")
            "muteme" -> send("MUTE", "nick" to "Bot", "data" to me, "duration" to 90)
            "unmuteme" -> send("UNMUTE", "nick" to "System", "data" to me)
            "spotlight" -> {
                say("DemoStar", "what a take", 1_700_000_000_000)
                val row = home.chat.rows.filterIsInstance<MessageRow>().last { it.person.nick == "DemoStar" }
                send("SPOTLIGHT", "key" to row.hash(), "spotlightedBy" to "DemoMod")
            }
            "card" -> home.chat.openCard("DemoNice")
            "connect" -> home.chat.handle("NAMES", """{"nicks":["DemoNice","DemoPal"]}""")
            "open" -> home.inbox.openWith("DemoPal")
            "write" -> Log.i("Demo", "whisper result: ${home.chat.whisper("DemoPal", "hi there")}")
            "writebad" -> { home.chat.whisper("DemoPal", "please refuse"); home.chat.handle("ERR", """{"description":"privmsgbanned"}""") }
            "self" -> Log.i("Demo", "whisper result: ${home.chat.whisper(me, "hi")}")
            "watch" -> { home.inbox.closeThread(); home.tab = HomeActivity.WATCH }
            "vote" -> { home.chat.draft = "2"; home.chat.send() }
            "ignore" -> { say("DemoNice", "before"); home.chat.draft = "/ignore DemoNice"; home.chat.send(); say("DemoNice", "after", now + 1) }
            "unignore" -> { home.chat.draft = "/unignore DemoNice"; home.chat.send(); say("DemoNice", "back", now + 2) }
            "slash" -> for (c in listOf("/w DemoPal yo", "/r", "/nonsense", "/me waves")) { home.chat.draft = c; home.chat.send(); Log.i("Demo", "$c -> '${home.chat.draft}'") }
            "bad" -> for ((e, d) in listOf("MSG" to "{oops", "POLLSTART" to "{}", "HISTORY" to "null", "PAIDEVENTS" to "null", "SPOTLIGHTS" to "null", "NEWTHING" to "{\"a\":1}", "DONATION" to "{}")) home.chat.handle(e, d)
            "loadmentions" -> home.inbox.loadMentions()
            "rows" -> Log.i("Demo", "rows: " + home.chat.rows.takeLast(6).joinToString(" | ") {
                when (it) { is MessageRow -> "${it.person.nick}: ${it.text}"; is NoticeRow -> "[${it.kind}] ${it.text}"; is EventRow -> "<${it.kind}> ${it.title}"; is ComboRow -> it.emote }
            }.take(700))
            // Replies as if typed into the alert.
            "reply" -> for (text in listOf("on my way", " ")) {
                val typed = android.os.Bundle().apply { putCharSequence(Alerts.REPLY, text) }
                val intent = Intent(home, ReplyReceiver::class.java).putExtra(Alerts.OPEN_WHISPER, "DemoPal")
                android.app.RemoteInput.addResultsToIntent(arrayOf(android.app.RemoteInput.Builder(Alerts.REPLY).build()), intent, typed)
                ReplyReceiver().onReceive(home, intent)
            }
            "alertson", "alertsoff" -> home.app.alerts.let { it.liveOn = what == "alertson"; it.chatOn = what == "alertson" }
            "pagemain", "pagechat", "pagealerts", "pageprofile", "pagewords", "pageignored", "pagenotes" -> {
                home.tab = HomeActivity.YOU
                home.page = Page.valueOf(what.removePrefix("page").uppercase())
            }
            // Sizes and turns only this app, so the phone's own settings stay as they are.
            "sideways" -> home.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            "upright" -> home.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "tablet", "phone" -> home.setContent {
                val density = if (what == "tablet") 1.6f else home.resources.displayMetrics.density
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density),
                ) {
                    // As wide for its height as a real tablet.
                    val size = home.resources.displayMetrics
                    val short = minOf(size.widthPixels, size.heightPixels)
                    val long = if (what == "tablet") short * 3 / 2 else maxOf(size.widthPixels, size.heightPixels) + 1000
                    val wide = size.widthPixels > size.heightPixels
                    androidx.compose.foundation.layout.Box(
                        with(androidx.compose.ui.unit.Density(density)) {
                            if (wide) androidx.compose.ui.Modifier.widthIn(max = long.toDp()) else androidx.compose.ui.Modifier.heightIn(max = long.toDp())
                        },
                    ) { AppTheme { HomeScreen(home) } }
                }
            }
            "hide" -> home.panelHidden = true
            "icon" -> {
                val icon = home.packageManager.getApplicationIcon(home.packageName)
                val picture = android.graphics.Bitmap.createBitmap(1040, 512, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(picture)
                icon.setBounds(0, 0, 512, 512); icon.draw(canvas)
                (icon as? android.graphics.drawable.AdaptiveIconDrawable)?.monochrome?.let {
                    canvas.clipRect(528, 0, 1040, 512); canvas.drawColor(0xFF23405E.toInt())
                    it.setTint(0xFFCFE5FF.toInt()); it.setBounds(528 - 128, -128, 1040 + 128, 512 + 128); it.draw(canvas)
                }
                home.openFileOutput("icon.png", 0).use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            // An old message must stay gone once it arrived, and come back if it was refused.
            "resend" -> {
                fun error(code: String) = home.chat.handle("ERR", """{"description":"$code"}""")
                home.chat.draft = "arrived"; home.chat.send(); say(me, "arrived"); error("alreadyvoted")
                val first = home.chat.draft
                home.chat.draft = "refused"; home.chat.send(); error("throttled")
                val second = home.chat.draft
                home.chat.draft = "again"; home.chat.send(); home.chat.whisper("DemoPal", "please refuse"); error("privmsgbanned")
                Log.i("Demo", "resend: '$first' '$second' '${home.chat.draft}'")
                home.chat.draft = ""
            }
            "words" -> {
                home.chat.handle("NAMES", """{"nicks":["DemoNice","demopal","The"]}""")
                fun show(text: String) = home.chat.tokens(text, null).joinToString("") {
                    when (it) { is Words -> it.text; is LinkToken -> "<${it.url}|${it.stream}>"; is StreamToken -> "<${it.hash}>"; is NameToken -> "[${it.nick}]"; is EmoteToken -> it.name }
                }
                val tests = listOf(
                    "see https://example.com/a. ok" to "see <https://example.com/a|null>. ok", "(https://example.com/a)" to "(<https://example.com/a|null>)",
                    "https://en.wikipedia.org/wiki/A_(b)" to "<https://en.wikipedia.org/wiki/A_(b)|null>", "example.ai, example.app/x!" to "<https://example.ai|null>, <https://example.app/x|null>!",
                    "wait...what 1.5 v2.0 me@example.com etc." to "wait...what 1.5 v2.0 me@example.com etc.", "https://youtu.be/dPmLveKE_wY?si=abc" to "<https://youtu.be/dPmLveKE_wY?si=abc|#youtube/dPmLveKE_wY>",
                    "\"twitch.tv/xqc\"" to "\"<https://twitch.tv/xqc|#twitch/xqc>\"", "#kick/xqc, hi" to "<#kick/xqc>, hi", "https:// #1 a:b" to "https:// #1 a:b",
                    "hey DemoNice, @Someone the demopal" to "hey [DemoNice], [Someone] the [demopal]", "demopal's kick.com/xqc" to "[demopal]'s <https://kick.com/xqc|#kick/xqc>",
                )
                tests.forEach { (text, right) -> show(text).let { if (it != right) Log.i("Demo", "words WRONG: $text gave $it") } }
                Log.i("Demo", "words done ${tests.size}")
                val live = listOf(
                    LiveCheck.isNew(100_000, 0, 0, false, 100_100) to true, LiveCheck.isNew(118_000, 100_000, 117_500, false, 118_100) to false,
                    LiveCheck.isNew(100_000, 100_000, 100_100, true, 130_000) to false, LiveCheck.isNew(190_000, 100_000, 117_500, false, 190_100) to true,
                    LiveCheck.isNew(null, 0, 100_000, false, 100_500) to false, LiveCheck.isNew(null, 0, 100_000, false, 110_000) to true,
                )
                Log.i("Demo", "golive ${live.count { it.first == it.second }}/${live.size}")
            }
            "rainbow" -> for ((nick, flair) in listOf("DemoRainbow" to "flair33", "DemoFour" to "flair8", "DemoOne" to "flair13", "DemoPlain" to "none")) {
                home.chat.handle("MSG", JSONObject().put("nick", nick).put("id", 6).put("features", JSONArray().put("subscriber").put(flair)).put("data", "hello from $nick").put("timestamp", now).toString())
            }
            "sites" -> home.streams.handle("dggApi:embeds", """[{"platform":"angelthump","id":"demothump","count":9},{"platform":"linkers","id":"demolinks","count":4}]""")
            "links2" -> { say("DemoNice", "look (https://youtu.be/dPmLveKE_wY) and kick.com/xqc, @DemoPal and DemoNice."); say("DemoPal", "nothing here") }
            "tag" -> for (c in listOf("/tag DemoNice sky helped me with a poll", "/tag DemoNice", "/tag DemoPal red", "/untag DemoPal")) {
                home.chat.draft = c; home.chat.send()
                Log.i("Demo", "$c -> " + home.settings.tags.map { "${it.key}:${it.value.color}:${it.value.note}" })
            }
            "untag" -> { home.chat.draft = "/untag DemoNice"; home.chat.send() }
            "find" -> { home.tab = HomeActivity.WATCH; home.chat.search = "demonice" }
            "nofind" -> home.chat.search = null
            "sleepsoon" -> home.sleepIn(6000)
            "pin" -> { send("PIN", "nick" to "DemoMod", "data" to "a pinned test", "uuid" to "demo-pin"); Log.i("Demo", "pin shown=${home.chat.pinned != null}") }
            "longpin" -> send("PIN", "nick" to "DemoMod", "data" to "This pinned message goes on for a while Smadge ".repeat(11), "uuid" to "demo-long")
            "hidepin" -> home.chat.hidePin()
            "showpin" -> home.chat.showPin()
            "emotes" -> for (n in listOf("CHILLS", "GatoPls", "RaveDoge", "SHROOMSTINY", "BINGQILIN", "Smadge", "dggL", "AMOGUS", "Chatting", "ALARMA", "AlienPls")) say("Demo$n", "$n is here", now)
            "combo" -> for (n in 1..3) say("Demo$n", "CHILLS", now + n)
            "left", "right" -> home.settings.chatLeft = what == "left"
            "narrow" -> home.settings.width = 0
            "broad" -> home.settings.width = 2
            "always", "moment" -> home.settings.alwaysMoving = what == "always"
            "full", "small" -> home.showFullscreen(what == "full")
            "popups" -> Log.i("Demo", "popup=${home.popup?.title}/${home.popup?.text} broken=${Images.broken.keys}")
            "manystreams" -> home.streams.handle("dggApi:embeds", """[{"platform":"kick","id":"few","count":2},{"platform":"twitch","id":"many","count":312}]""")
            "closepoll" -> { home.chat.poll?.let(home.chat::closePoll); home.chat.handle("CLOSE", ""); play(home, "poll"); Log.i("Demo", "poll closed=${home.chat.poll?.closed}") }
            "ignorepal" -> { home.chat.draft = "/ignore DemoPal"; home.chat.send(); Log.i("Demo", "ignored: unread=${home.inbox.unread} hidden=${home.chat.hides("DemoPal", "")}") }
            "unignorepal" -> { home.chat.draft = "/unignore DemoPal"; home.chat.send() }
            // Behaves like another app's sound: a call for 3 seconds, or music that stays.
            "call", "music" -> {
                val audio = home.getSystemService(android.media.AudioManager::class.java)
                val kind = if (what == "call") android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else android.media.AudioManager.AUDIOFOCUS_GAIN
                val request = android.media.AudioFocusRequest.Builder(kind).setOnAudioFocusChangeListener({}, mainHandler).build()
                Log.i("Demo", "$what asked: ${audio.requestAudioFocus(request)}")
                mainHandler.postDelayed({ audio.abandonAudioFocusRequest(request) }, 3000)
            }
            "play" -> home.site.play()
            "pause" -> home.site.pause()
            "back" -> home.moveTaskToBack(true)
            "playkick" -> home.play("#kick/xqc")
            "sound" -> Log.i("Demo", "sound: playing=${home.site.playing} listening=${home.site.listening} visible=${home.visible} floating=${home.floating} sleep=${home.sleepAt > 0}")
            "pineapple" -> say("DemoNice", "I like pineapple", now)
            "login" -> home.chat.handle("ME", user("DemoMe").toString())
            "logout" -> home.chat.handle("ME", "null")
            "sitefail" -> (home.link as Fake).settingsFail = true
            "ignoredsays" -> say("DemoIgnored", "you should not see this", now)
            "check" -> Log.i("Demo", "check: highlighted=${home.chat.rows.filterIsInstance<MessageRow>().filter { "pineapple" in it.text }.map { it.aboutMe }} " +
                "ignoredShown=${home.chat.rows.any { it is MessageRow && it.person.nick == "DemoIgnored" }} words=${home.settings.words} people=${home.chat.people} unread=${home.inbox.unread}")
            "count" -> { home.tab = HomeActivity.WATCH; home.inbox.connected(home.chat.me?.nick) }
            "streams" -> home.tab = HomeActivity.STREAMS
            "links" -> {
                val id = "e0829d59-8b57-4266-8f29-003543e339f3"
                val tests = listOf(
                    "twitch.tv/xqc" to "#twitch/xqc", "www.twitch.tv/videos/174256129?filter=archives" to "#twitch-vod/174256129",
                    "https://www.twitch.tv/a/clip/ObeseFrigid?filter=clips" to "#twitch-clip/ObeseFrigid",
                    "https://clips.twitch.tv/Single-NR0" to "#twitch-clip/Single-NR0",
                    "https://www.youtube.com/watch?v=tZ_gn0E87Qo&t=5" to "#youtube/tZ_gn0E87Qo?t=5", "https://youtu.be/dPmLveKE_wY" to "#youtube/dPmLveKE_wY",
                    "https://m.youtube.com/live/EHs-_2ddcUQ?feature=share" to "#youtube/EHs-_2ddcUQ", "https://kick.com/destiny" to "#kick/destiny",
                    "https://kick.com/destiny/videos/$id" to "#kick-vod/destiny/$id", "kick/xqc" to "#kick/xqc", " #kick/xqc " to "#kick/xqc",
                    "https://rumble.com/embed/v5abc/?pub=1" to "#rumble/v5abc", "https://linkers.ooo/user/nuddel" to "#linkers/nuddel",
                    "https://angelthump.com/yodime" to "#angelthump/yodime", "https://player.angelthump.com/?channel=yodime" to "#angelthump/yodime", "https://player.angelthump.com/" to null,
                    "https://www.destiny.gg/bigscreen#kick/xqc" to "#kick/xqc", "https://example.com/x" to null, "hello" to null, "" to null,
                    "https://www.youtube.com/" to null, "mailto:x@y" to null, "https://rumble.com/v5-title.html" to null,
                )
                val bad = tests.filter { Streams.hashOf(it.first) != it.second }
                Log.i("Demo", "links ${tests.size - bad.size}/${tests.size} ok, wrong: ${bad.map { it.first + " gave " + Streams.hashOf(it.first) }}")
            }
            "live", "liveoff" -> home.streams.handle("dggApi:streamInfo", """{"streams":{"youtube":{"live":${what == "live"},"status_text":"demo stream","started_at":"2026-12-24T19:00:00+0000","viewers":1200,"preview":null},"kick":{"live":${what == "live"},"viewers":345,"status_text":"demo stream"}}}""")
            "host" -> home.streams.handle("dggApi:hosting", """{"platform":"kick","id":"demohost","displayName":"DemoHost","preview":null}""")
            "unhost" -> home.streams.handle("dggApi:hosting", "null")
            "badstreams" -> for ((e, d) in listOf("streamInfo" to "null", "embeds" to "{}", "hosting" to "[]", "videos" to "[{}]", "events" to "[{},3]", "events" to "null")) home.streams.handle("dggApi:$e", d)
            "alertlive" -> home.app.alerts.showLive("demo stream")
            // Shows what an alert would look like, without changing your alert settings.
            "alertwhisper" -> { home.app.alerts.showWhisper("DemoPal", "psst, are you there?"); home.app.alerts.showWhisper("DemoPal", "hello?") }
            "alertmention" -> home.app.alerts.showMention("DemoNice mentioned you", "hey $me nice one")
            "nsfw" -> { say("DemoNice", "NSFW something"); say("DemoNice", "what the fuck https://example.com/${"a".repeat(120)}"); say("DemoNice", "$me hello DemoPal") }
            "set" -> with(home.settings) { hideNsfw = true; censor = true; showTime = true; hideBadges = true; removed = Settings.REMOVE; setInList(Settings.WORDS, "banana", true) }
            "settings" -> Log.i("Demo", with(home.settings) { "nsfw=$hideNsfw censor=$censor time=$showTime badges=${!hideBadges} removed=$removed words=${words.size} size=$size waiting=${waiting.size} stars=$favorites" })
            "state" -> Log.i(
                "Demo",
                "unread=${home.inbox.unread} open=${home.inbox.open?.nick} msgs=${home.inbox.open?.messages?.size} " +
                    "poll=${home.chat.poll?.votes}/${home.chat.poll?.total} mine=${home.chat.poll?.myVote} support=${home.chat.support.size} " +
                    "times=${timeOf("2026-12-24T19:00:00+0000")},${timeOf("2026-12-24T19:00:00.000Z")},${timeOf(1_798_138_800)},${timeOf("bad")} " +
                    "muted=${(home.chat.mutedUntil - now) / 1000}s talks=${home.inbox.conversations.map { "${it.nick}:${it.unread}" }} mentions=${home.inbox.mentions?.size} err=${home.inbox.open?.error} talkdraft='${home.inbox.open?.draft}' failed=${home.inbox.open?.messages?.count { it.failed }} card=${home.chat.card?.details != null}/${home.chat.card?.older?.size} " +
                    "draft='${home.chat.draft}' sent=${(home.link as Fake).log.takeLast(4)}",
            )
        }
    }

    private class Fake(private val home: HomeActivity) : Link {
        val log = ArrayList<String>()
        private var read = false
        var settingsFail = false

        override fun send(name: String, data: JSONObject) {
            log += "$name $data"
            if (name == "CASTVOTE") home.chat.handle("VOTECOUNTED", """{"vote":${data.getString("vote")}}""")
            if (name == "PRIVMSG" && !data.getString("data").contains("refuse")) home.chat.handle("PRIVMSGSENT", "")
        }

        /** Stands in for the settings saved on the site. */
        var saved = """[["schemaversion",2],["newthing",{"a":[1,null]}],["ignorenicks",["demoignored"]],["customhighlight",["pineapple"]],["favoriteemotes",["LUL","OMEGALUL"]],["taggednicks",[["demoold","green"]]],["taggednotes",[["demoold","from the site"]]]]"""

        override fun ask(path: String, post: Boolean, body: String?, done: (Int, String?) -> Unit) {
            if (body != null) {
                Log.i("Demo", "saved to the site: $body")
                if (!settingsFail) saved = body
                mainHandler.postDelayed({ done(if (settingsFail) 500 else 200, "") }, 300)
                return
            }
            fetch(path, post) { done(if (it == null) 0 else 200, it) }
        }

        override fun fetch(path: String, post: Boolean, done: (String?) -> Unit) {
            log += "${if (post) "POST " else ""}$path"
            val body = when {
                "/unread-count" in path -> """{"success":true,"data":{"count":${if (read) 0 else 2}}}"""
                "/conversations" in path -> """{"success":true,"data":{"more":false,"nextPageOffset":null,"results":[
                    {"username":"DemoPal","userId":1,"lastMessage":"see you there","timestamp":"2026-12-24T19:00:00+0000","lastMessageFromMe":false,"unread":2},
                    {"username":"DemoOld","userId":2,"lastMessage":"thanks!","timestamp":"2026-11-02T10:00:00+0000","lastMessageFromMe":true,"unread":0}]}}"""
                "/inbox" in path -> { read = true; """[{"from":"DemoPal","message":"see you there","timestamp":"2026-12-24T19:00:00+0000"},
                    {"from":"${home.chat.me?.nick}","message":"are you coming? OMEGALUL","timestamp":"2026-12-24T18:55:00+0000"}]""" }
                "/mentions" in path -> """{"success":true,"data":[{"nick":"DemoNice","text":"hey ${home.chat.me?.nick} nice one","date":1798138800}]}"""
                "/userinfo" in path -> """{"success":true,"data":{"id":5,"nick":"DemoNice","features":["subscriber","flair13"],"createdDate":"2016-03-08T01:48:44+00:00",
                    "bio":"Just a test person.","gender":"nonbinary","age":"25-34","watching":{"platform":"kick","id":"xqc"}}}"""
                "/stalk" in path -> """{"success":true,"data":{"nick":"DemoNice","lines":[{"timestamp":1798138800,"text":"an older message"}]}}"""
                "/me/settings" in path -> saved.takeUnless { settingsFail }
                else -> """{"success":true}"""
            }
            mainHandler.postDelayed({ done(body) }, 300)
        }
    }
}
