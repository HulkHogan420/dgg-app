package local.dgg.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

// The hidden page of the site that plays the video and brings chat, and how the rest of the app talks to it.

/** The way to the site. Paths are the site's own data addresses, starting with /api/. */
interface Link {
    /** Sends a line to chat, such as MSG {"data":"hi"}. */
    fun send(name: String, data: JSONObject)

    /** Gives the reply on the main thread, or null if it couldn't be reached. */
    fun fetch(path: String, post: Boolean = false, done: (String?) -> Unit) = ask(path, post, null) { _, body -> done(body) }

    /** Also gives the web status, such as 200. It is 0 if the site couldn't be reached. */
    fun ask(path: String, post: Boolean, body: String?, done: (status: Int, body: String?) -> Unit)
}

/**
 * The site's page behind the native screens. It plays the video and carries chat and stream data,
 * using the login saved in Android's browser engine. The helper hides everything on it but the video.
 */
class Site(
    private val activity: HomeActivity,
    private val onEvent: (event: String, data: String) -> Unit,
) : Link {
    private val app = activity.application as App

    /** The page, for the screen to show. Null until it starts and for a moment after a crash. */
    var page by mutableStateOf<WebPage?>(null)
        private set

    /** The video when the player's own full screen button was pressed. It is then a view of its own. */
    var fullView by mutableStateOf<View?>(null)
        private set
    private var leaveFull: (() -> Unit)? = null

    /** The way to the helper in the page. */
    private var port: JavaScriptReplyProxy? = null

    /** The way to the frame that has the video, and that frame's name for itself. */
    private var player: JavaScriptReplyProxy? = null
    private var playerId = ""
    private var pausedByApp = false

    /** Something would be playing if the video wasn't hidden. */
    private var heldBack = false
    private var lastCrash = 0L

    /** Something to watch that was chosen before the page was ready. */
    private var wanted: String? = null

    var playing by mutableStateOf(false)
        private set

    /** Only the sound plays on, with the screen off or behind other apps. */
    var listening = false
        private set
    private val headphones = Headphones(activity) { player?.postMessage("pause") }
    var fullscreen by mutableStateOf(false)
        private set

    fun start() {
        val needed = listOf(WebViewFeature.DOCUMENT_START_SCRIPT, WebViewFeature.WEB_MESSAGE_LISTENER)
        if (!needed.all(WebViewFeature::isFeatureSupported)) {
            EventLog.add("Android System WebView is too old")
            activity.toast("Your phone's browser engine (WebView) is too old. Update it, then open DGG again")
            onEvent("CLOSE", "")
            return
        }
        EventLog.add("Engine: ${WebViewCompat.getCurrentWebViewPackage(activity)?.versionName}")
        val page = make()
        preferPlatform()
        page.loadUrl(Links.HOME)
    }

    /** Builds the page, with our scripts in it before anything of the site runs. */
    private fun make(): WebPage {
        val new = WebPage(activity)
        new.settings.mediaPlaybackRequiresUserGesture = false
        // The phone's text size is for reading, not for the player's buttons.
        new.settings.textZoom = 100
        new.overScrollMode = View.OVER_SCROLL_NEVER
        new.setOnLongClickListener { true }
        // Chat has to go on in the background, so Android shouldn't close the page first.
        new.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        new.webViewClient = Navigation()
        new.webChromeClient = Window()
        val site = setOf("https://${Links.DOMAIN}", "https://*.${Links.DOMAIN}")
        val everywhere = setOf("*")
        WebViewCompat.addWebMessageListener(new, "dggApp", site) { from, message, _, isMainFrame, reply ->
            if (isMainFrame && from === page) message.data?.let { onMessage(JSONObject(it), reply) }
        }
        WebViewCompat.addWebMessageListener(new, "dggVideo", everywhere) { from, message, _, _, reply ->
            if (from === page) message.data?.let { onVideo(JSONObject(it), reply) }
        }
        WebViewCompat.addDocumentStartJavaScript(new, script("helper"), site)
        WebViewCompat.addDocumentStartJavaScript(new, script("video"), everywhere)
        WebViewCompat.addDocumentStartJavaScript(new, script("kick"), setOf("https://player.kick.com"))
        WebViewCompat.addDocumentStartJavaScript(new, script("angelthump"), setOf("https://player.angelthump.com"))
        page = new
        return new
    }

    private var preference: ScriptHandler? = null

    /** What the site calls the platform chosen in the settings. Null to leave it at the last one used. */
    private val platform get() = activity.settings.platformName

    /**
     * Has Destiny's stream open on the chosen platform from the next time the page starts. The site remembers the
     * last one used, so that is set before it looks. Only once for each choice, so switching by hand lasts.
     */
    fun preferPlatform() {
        preference?.remove()
        preference = null
        val page = page ?: return
        val name = platform ?: return
        val script = """
            if (window === window.top && sessionStorage.getItem("dggPlatform") !== "$name") {
              sessionStorage.setItem("dggPlatform", "$name");
              localStorage.setItem("savedPlatform", "$name");
            }"""
        preference = WebViewCompat.addDocumentStartJavaScript(page, script, setOf("https://www.${Links.DOMAIN}"))
    }

    /** Goes to the chosen platform right away, if Destiny's stream is on and live there. */
    fun switchToPreferred() {
        val name = platform ?: return
        if (port != null && activity.streams.current.isEmpty() && name in activity.streams.live) command("switch", name)
    }

    /** Destiny is offline, so his next stream is a new one: that opens on the chosen platform too. */
    fun offline() {
        platform?.let { if (port != null) command("prefer", it) }
    }

    private fun script(name: String) = activity.resources.assets.open("helper/$name.js").bufferedReader().use { it.readText() }

    fun close() {
        mainHandler.removeCallbacks(silent)
        mainHandler.removeCallbacks(again)
        headphones.close()
        listening = false
        ListenService.stop()
        fullView = null
        page?.end()
        page = null
        port = null
        player = null
    }

    private val waiting = HashMap<Int, (Int, String?) -> Unit>()
    private var nextRequest = 0

    override fun ask(path: String, post: Boolean, body: String?, done: (Int, String?) -> Unit) {
        val port = port ?: return done(0, null)
        val id = nextRequest++
        waiting[id] = done
        val request = JSONObject().put("id", id).put("path", path).put("post", post).put("body", body)
        port.postMessage(JSONObject().put("cmd", "fetch").put("text", request.toString()).toString())
        mainHandler.postDelayed({ waiting.remove(id)?.invoke(0, null) }, 20_000)
    }

    private fun answer(data: String) {
        val json = JSONObject(data)
        // Refusals come with a body that explains them, so only a failed connection counts as nothing.
        val status = json.optInt("status")
        waiting.remove(json.optInt("id"))?.invoke(status, if (status == 0) null else json.optString("body"))
    }

    override fun send(name: String, data: JSONObject) = command("send", "$name $data")

    /** Shows a stream by its short address, such as #kick/name. Empty means Destiny's own stream. */
    fun watch(hash: String) {
        if (port == null) wanted = hash else command("watch", hash)
    }

    fun changePlatform() = command("platform", "")

    fun reconnect() = command("reconnect", "")

    /** Asks for the badges of those of [nicks] who are in chat. They arrive as a LOOKS event. */
    fun askLooks(nicks: Collection<String>) = command("looks", JSONArray(nicks).toString())

    /** Asks for everyone in chat. They arrive as a USERS event. */
    fun askPeople() = command("people", "")

    fun reload() {
        val page = page ?: return reopen()
        lost()
        failed = false
        mainHandler.removeCallbacks(again)
        page.reload()
    }

    /** The page is gone or starts over, so nothing can be asked of it for now. */
    private fun lost() {
        port = null
        player = null
        if (playing) playingChanged(false)
        onEvent("CLOSE", "")
    }

    private fun command(name: String, text: String) {
        val port = port ?: return onEvent("ERR", """{"description":"notconnected"}""")
        port.postMessage(JSONObject().put("cmd", name).put("text", text).toString())
    }

    fun togglePlay() {
        if (playing) pause() else play()
    }

    fun play() {
        player?.postMessage("play")
    }

    /** Tells the player whether it is in the floating window, where there is no room for its buttons. */
    fun tellFloating() {
        player?.postMessage(if (activity.floating) "floating" else "back")
    }

    /** Pauses until you press play. */
    fun pause() {
        pausedByApp = false
        player?.postMessage("pause")
    }

    /** Stops the video because it was hidden. */
    fun holdBack() {
        if (!playing) return
        pause()
        heldBack = true
    }

    /** The video is back on screen. */
    fun release(carryOn: Boolean) {
        if (heldBack && carryOn) play()
        heldBack = false
    }

    fun exitFullscreen() {
        val leave = leaveFull
        leftFull()
        leave?.invoke()
    }

    private fun leftFull() {
        if (fullView == null) return
        fullView = null
        leaveFull = null
        fullscreenChanged(false)
    }

    fun shown() {
        page?.onResume()
        if (failed) {
            failures = 0
            mainHandler.removeCallbacks(again)
            again.run()
        }
        if (listening) {
            listening = false
            ListenService.stop()
        }
        if (pausedByApp) play()
        pausedByApp = false
    }

    /** For when a screen of the app went away. If another took its place, such as subscribing, the video plays on. */
    fun hidden() {
        CookieManager.getInstance().flush()
        if (app.onScreen || listening) return
        if (playing && activity.listenOnLeave && ListenService.start(activity)) {
            // The page just goes on, as nobody tells it that it isn't on screen.
            listening = true
            return
        }
        if (playing) pauseForNow()
        page?.onPause()
    }

    /** Ends playing in the background. */
    fun stopListening() {
        if (!listening) return
        listening = false
        pause()
        page?.onPause()
        ListenService.stop()
    }

    private fun pauseForNow() {
        pausedByApp = true
        player?.postMessage("pause")
    }

    /** From the helper: something chat or the site said, a reply, or a line for the log. */
    private fun onMessage(json: JSONObject, from: JavaScriptReplyProxy) {
        if (json.has("type")) return EventLog.add(json.optString("text"))
        port = from
        wanted?.let { command("watch", it) }
        wanted = null
        val event = json.optString("event")
        val data = json.optString("data")
        when (event) {
            "HELLO" -> {}
            "REPLY" -> answer(data)
            else -> onEvent(event, data)
        }
    }

    /** From a frame with a video: whether it plays. While it does, this comes every few seconds. */
    private fun onVideo(json: JSONObject, from: JavaScriptReplyProxy) {
        val id = json.optString("id")
        when (json.optString("state")) {
            "playing" -> {
                val new = !playing || id != playerId
                player = from
                playerId = id
                mainHandler.removeCallbacks(silent)
                mainHandler.postDelayed(silent, 12_000)
                if (new) started()
            }
            // One that is only ready must not take the place of one that plays.
            "paused" -> if (id == playerId || !playing) {
                player = from
                playerId = id
                if (playing) playingChanged(false)
            }
            else -> if (id == playerId) {
                player = null
                if (playing) playingChanged(false)
            }
        }
    }

    /** The frame that played was taken away without a word, such as when another stream was chosen. */
    private val silent = Runnable { if (playing) playingChanged(false) }

    private fun started() {
        playingChanged(true)
        if (activity.floating) tellFloating()
        when {
            // Streams start by themselves when the page loads.
            activity.settings.videoHidden -> holdBack()
            !app.onScreen && !listening -> pauseForNow()
        }
    }

    private fun playingChanged(on: Boolean) {
        playing = on
        if (on) headphones.watch() else {
            mainHandler.removeCallbacks(silent)
            headphones.close()
        }
        activity.onPlayingChanged()
        ListenService.update()
    }

    /** How often in a row the page didn't load, and whether that is so now. */
    private var failures = 0
    private var failed = false

    private val again = Runnable {
        failed = false
        page?.reload()
    }

    /** Tries again after a while, and sooner if you come back to the app. */
    private fun failed(why: String) {
        failed = true
        failures++
        val wait = retryAfter(failures, app.onScreen)
        EventLog.add("The site didn't load: $why. Trying again in ${wait / 1000} s")
        mainHandler.removeCallbacks(again)
        mainHandler.postDelayed(again, wait)
    }

    private inner class Navigation : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // Players may load what they like in their own frames, but not open other apps.
            if (!request.isForMainFrame) return request.url.scheme?.lowercase() !in setOf("https", "about", "blob", "data")
            if (Links.kindOf(url) == Links.Kind.SITE) return false
            activity.openLink(url)
            return true
        }

        /** Without a connection there is no page, so nothing in it could try again. */
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || view !== page) return
            lost()
            failed("${error.description}")
        }

        /** The site answered, but only that something is wrong there. Chat may still work, so that is left alone until then. */
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (request.isForMainFrame && view === page && response.statusCode >= 500) failed("error ${response.statusCode}")
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view === page && !failed) failures = 0
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === page) recover(if (detail.didCrash()) "crashed" else "was closed by Android to free memory")
            return true
        }
    }

    private inner class Window : PageWindow(activity::openLink) {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullView != null) return callback.onCustomViewHidden()
            leaveFull = callback::onCustomViewHidden
            view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            fullView = view
            fullscreenChanged(true)
        }

        override fun onHideCustomView() = leftFull()
    }

    private fun fullscreenChanged(on: Boolean) {
        fullscreen = on
        activity.showFullscreen(on)
    }

    private fun recover(what: String) {
        EventLog.add("Video page $what")
        val old = page
        page = null
        preference = null
        leftFull()
        lost()
        old?.end()
        val now = SystemClock.elapsedRealtime()
        // Wait longer if it keeps happening, so it can't spin.
        mainHandler.postDelayed(::reopen, if (now - lastCrash < 30_000) 20_000 else 500)
        lastCrash = now
    }

    /** Starts the page again if it crashed. */
    fun reopen() {
        if (activity.isDestroyed || page != null || lastCrash == 0L) return
        val new = make()
        failed = false
        mainHandler.removeCallbacks(again)
        if (!app.onScreen && !listening) new.onPause()
        // Carry on with what was being watched.
        wanted = null
        new.loadUrl(Links.HOME + activity.streams.current)
    }
}

/** Opens a page of the site in the app's own sheet, and anything else in the phone's browser. */
fun HomeActivity.openLink(url: String) {
    when (Links.kindOf(url)) {
        Links.Kind.SITE -> openSheet(url)
        Links.Kind.BLOCKED -> EventLog.add("Blocked a link")
        else -> try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            toast("No app can open that link")
        }
    }
}
