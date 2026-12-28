package local.dgg.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.SlowScriptResponse
import org.mozilla.geckoview.WebExtension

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
 * using the login saved in the browser engine. The helper hides everything on it but the video.
 */
class Site(
    private val activity: HomeActivity,
    private val onEvent: (event: String, data: String) -> Unit,
) : Link {
    private val app = activity.application as App
    val session = GeckoSession()
    private var port: WebExtension.Port? = null
    private var player: MediaSession? = null
    private var pausedByApp = false

    /** Something would be playing if the video wasn't hidden. */
    private var heldBack = false
    private var lastCrash = 0L

    /** Shows the page. After a crash it must let go of the page and take it again, or it stays black. */
    var view: GeckoView? = null

    /** Something to watch that was chosen before the page was ready. */
    private var wanted: String? = null

    var playing by mutableStateOf(false)
        private set

    /** Only the sound plays on, with the screen off or behind other apps. */
    var listening = false
        private set
    private val turns = Turns(activity, { player?.pause() }, { player?.play() })
    var fullscreen by mutableStateOf(false)
        private set

    fun start() {
        session.navigationDelegate = Navigation()
        session.contentDelegate = Content()
        session.permissionDelegate = Permissions()
        session.mediaSessionDelegate = Media()
        session.promptDelegate = Prompts(activity, Files(activity))
        session.open(app.runtime)
        app.runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/helper/", Extensions.HELPER_ID)
            .accept(
                { helper ->
                    helper?.let { session.webExtensionController.setMessageDelegate(it, messages, "dgg") }
                    session.loadUri(Links.HOME)
                },
                { error ->
                    EventLog.add("Site helper FAILED: $error")
                    onEvent("CLOSE", "")
                },
            )
    }

    fun close() {
        app.nativeChat = false
        turns.close()
        listening = false
        ListenService.stop()
        session.close()
    }

    private val waiting = HashMap<Int, (Int, String?) -> Unit>()
    private var nextRequest = 0

    override fun ask(path: String, post: Boolean, body: String?, done: (Int, String?) -> Unit) {
        val port = port ?: return done(0, null)
        val id = nextRequest++
        waiting[id] = done
        val request = JSONObject().put("id", id).put("path", path).put("post", post).put("body", body)
        port.postMessage(JSONObject().put("cmd", "fetch").put("text", request.toString()))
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

    /** Asks for everyone in chat. They arrive as a USERS event. */
    fun askPeople() = command("people", "")

    fun reload() {
        if (session.isOpen) session.reload() else reopen()
    }

    private fun command(name: String, text: String) {
        val port = port ?: return onEvent("ERR", """{"description":"notconnected"}""")
        port.postMessage(JSONObject().put("cmd", name).put("text", text))
    }

    fun togglePlay() {
        if (playing) pause() else play()
    }

    fun play() {
        player?.play()
    }

    /** Pauses until you press play. */
    fun pause() {
        pausedByApp = false
        turns.forget()
        player?.pause()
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

    fun exitFullscreen() = session.exitFullScreen()

    fun shown() {
        session.setActive(true)
        if (listening) {
            listening = false
            session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
            ListenService.stop()
            showPage()
        }
        if (pausedByApp) player?.play()
        pausedByApp = false
    }

    fun hidden() {
        // Another screen of the app, such as Website view, has its own sound.
        if (playing && activity.listenOnLeave && !app.onScreen && ListenService.start(activity)) {
            listening = true
            session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
            // The view would hide the page along with itself, and a hidden page can't start playing again.
            view?.releaseSession()
            session.setActive(false)
            session.setActive(true)
            return
        }
        if (playing) pauseForNow()
        session.setActive(false)
    }

    /** Ends playing in the background. */
    fun stopListening() {
        if (!listening) return
        listening = false
        pause()
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
        session.setActive(false)
        ListenService.stop()
        showPage()
    }

    /** Gives the page back to the view. */
    private fun showPage() {
        val view = view ?: return
        if (session.isOpen && view.session !== session) view.setSession(session)
    }

    private fun pauseForNow() {
        pausedByApp = true
        player?.pause()
    }

    private val messages = object : WebExtension.MessageDelegate {
        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val json = message as? JSONObject ?: return null
            return when (json.optString("type")) {
                "hello" -> GeckoResult.fromValue<Any>("""{"native":true}""")
                else -> {
                    EventLog.add(json.optString("text"))
                    null
                }
            }
        }

        override fun onConnect(newPort: WebExtension.Port) {
            newPort.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, from: WebExtension.Port) {
                    val json = message as? JSONObject ?: return
                    // The site's own chat frame also reports in before it is removed.
                    if (!json.has("event")) return
                    port = from
                    wanted?.let { command("watch", it) }
                    wanted = null
                    if (json.optString("event") == "REPLY") return answer(json.optString("data"))
                    onEvent(json.optString("event"), json.optString("data"))
                }

                override fun onDisconnect(from: WebExtension.Port) {
                    if (port !== from) return
                    port = null
                    onEvent("CLOSE", "")
                }
            })
        }
    }

    private inner class Navigation : GeckoSession.NavigationDelegate {
        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) return GeckoResult.allow()
            if (Links.kindOf(request.uri) == Links.Kind.SITE) return GeckoResult.allow()
            activity.openLink(request.uri)
            return GeckoResult.deny()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            activity.openLink(uri)
            return null
        }
    }

    private inner class Content : GeckoSession.ContentDelegate {
        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            fullscreen = fullScreen
            activity.showFullscreen(fullScreen)
        }

        override fun onSlowScript(geckoSession: GeckoSession, scriptFileName: String): GeckoResult<SlowScriptResponse>? =
            GeckoResult.fromValue(SlowScriptResponse.STOP)

        override fun onCrash(session: GeckoSession) = recover("crashed")

        override fun onKill(session: GeckoSession) = recover("was closed by Android to free memory")
    }

    private fun recover(what: String) {
        EventLog.add("Video page $what")
        playing = false
        turns.stopped()
        ListenService.update()
        player = null
        port = null
        if (fullscreen) {
            fullscreen = false
            activity.showFullscreen(false)
        }
        onEvent("CLOSE", "")
        val now = SystemClock.elapsedRealtime()
        // Wait longer if it keeps happening, so it can't spin.
        mainHandler.postDelayed(::reopen, if (now - lastCrash < 30_000) 20_000 else 500)
        lastCrash = now
    }

    /** Starts the page again if it isn't running. */
    fun reopen() {
        if (activity.isDestroyed || session.isOpen) return
        view?.releaseSession()
        session.open(app.runtime)
        session.setActive(app.onScreen || listening)
        if (!listening) view?.setSession(session)
        // Carry on with what was being watched.
        wanted = null
        session.loadUri(Links.HOME + activity.streams.current)
    }

    private inner class Permissions : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int>? {
            val allow = when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> true
                else -> false
            }
            return GeckoResult.fromValue(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        }
    }

    private inner class Media : MediaSession.Delegate {
        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            player = mediaSession
            playingChanged(true)
            when {
                // Streams start by themselves when the page loads.
                activity.settings.videoHidden -> holdBack()
                !activity.visible && !listening -> pauseForNow()
                // Refused, such as during a call. On screen it was your own choice.
                !turns.started() && !activity.visible -> pauseForNow()
            }
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) = playingChanged(false)
        override fun onStop(session: GeckoSession, mediaSession: MediaSession) = playingChanged(false)

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            player = null
            playingChanged(false)
        }
    }

    private fun playingChanged(on: Boolean) {
        playing = on
        if (!on) turns.stopped()
        activity.onPlayingChanged()
        ListenService.update()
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
