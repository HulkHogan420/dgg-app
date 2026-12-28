package local.dgg.app

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.SlowScriptResponse
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import kotlin.math.abs

/**
 * Website view: the whole site as in a browser, with your own scripts through Violentmonkey. The round DGG button has its menu.
 * Pages that the site opens in a new window, such as a login, come in a layer on top.
 */
class MainActivity : Activity() {
    private lateinit var runtime: GeckoRuntime
    private lateinit var extensions: Extensions
    private val files = Files(this)
    private lateinit var root: FrameLayout
    private lateinit var mainView: GeckoView
    private lateinit var mainSession: GeckoSession
    private lateinit var popupLayer: LinearLayout
    private lateinit var popupView: GeckoView
    private lateinit var popupTitle: TextView
    private lateinit var menuButton: TextView

    /** Popup pages, newest last: script installs, Violentmonkey settings, new windows. */
    private val popups = ArrayList<GeckoSession>()
    private val canGoBack = HashMap<GeckoSession, Boolean>()
    private var fullscreen: GeckoSession? = null

    /** Popups that have shown a real page. The rest are blank and can be closed automatically. */
    private val loaded = HashSet<GeckoSession>()

    /** Popups opened by a link to the site itself. Some of those only forward elsewhere. */
    private val fromSiteLink = HashSet<GeckoSession>()
    private val location = HashMap<GeckoSession, String>()

    /** Violentmonkey's menu. It sits on top but never counts as the active page. */
    private var scriptMenu: GeckoSession? = null
    private val playing = HashSet<GeckoSession>()
    private val players = HashMap<GeckoSession, MediaSession>()

    /** Players the app paused when it left the screen, to start again on return. */
    private val pausedByApp = HashSet<GeckoSession>()
    /** Players paused for another app's sound, such as a call. */
    private val silenced = ArrayList<GeckoSession>()
    private val turns = Turns(this, {
        silenced.clear()
        silenced += playing
        silenced.forEach { players[it]?.pause() }
    }) { silenced.forEach { players[it]?.play() } }
    private val app get() = application as App
    private val visible get() = app.onScreen
    private var reloadWhenVisible = false
    private var lastCrash = 0L

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val floatOnLeave get() = prefs.getBoolean("floatOnLeave", true)
    private val compact get() = prefs.getBoolean("compact", true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = (application as App).runtime
        extensions = Extensions(this, runtime, { compact }, { isInPictureInPictureMode }, ::showPopup, ::closePopup, ::showScriptMenu) {
            EventLog.add("Big Screen page is gone, so opening the front page")
            openMain(Links.ROOT)
        }
        buildViews()

        mainSession = GeckoSession()
        prepare(mainSession)
        mainSession.open(runtime)
        mainView.setSession(mainSession)
        extensions.setActive(mainSession, true)
        listenForPipButton()
        // Wait for the helper, so it is present on the first page load.
        extensions.start { mainSession.loadUri(Links.HOME) }
    }

    override fun onStart() {
        super.onStart()
        app.screens++
        app.website = true
        if (reloadWhenVisible) {
            reloadWhenVisible = false
            openMain(Links.HOME)
        }
        (listOf(mainSession) + popups).forEach { it.setActive(true) }
        pausedByApp.forEach { players[it]?.play() }
        pausedByApp.clear()
        applyAlertSettings()
    }

    override fun onStop() {
        app.screens--
        app.website = false
        // Chat may stay connected in the background, but the video shouldn't keep playing.
        playing.toList().forEach(::pauseForNow)
        (listOf(mainSession) + popups).forEach { it.setActive(false) }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Alerts.OPEN_STREAM, false)) {
            popups.toList().forEach(::closePopup)
            openMain(Links.HOME)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) = files.onResult(requestCode, data)

    override fun onDestroy() {
        unregisterReceiver(pipButton)
        turns.close()
        files.cleanUp()
        mainView.releaseSession()
        popupView.releaseSession()
        (popups + mainSession).forEach {
            extensions.unregister(it)
            it.close()
        }
        super.onDestroy()
    }

    @Deprecated("The replacement needs AndroidX; this is enough for the prototype")
    override fun onBackPressed() {
        val popup = popups.lastOrNull()
        val current = popup ?: mainSession
        when {
            fullscreen != null -> fullscreen?.exitFullScreen()
            canGoBack[current] == true -> current.goBack()
            popup != null -> closePopup(popup)
            else -> finish()
        }
    }

    // ---- Sessions -------------------------------------------------------------------------

    private fun prepare(session: GeckoSession) {
        session.navigationDelegate = Navigation()
        session.contentDelegate = Content()
        session.permissionDelegate = Permissions()
        session.promptDelegate = Prompts(this, files)
        session.mediaSessionDelegate = Media()
        extensions.register(session)
    }

    private fun showPopup(session: GeckoSession) {
        prepare(session)
        popups += session
        frontPopup()
    }

    private fun showScriptMenu(session: GeckoSession) {
        scriptMenu?.let(::closePopup)
        scriptMenu = session
        showPopup(session)
    }

    private fun openInPopup(url: String) {
        val session = GeckoSession()
        showPopup(session)
        session.open(runtime)
        session.loadUri(url)
    }

    private fun closePopup(session: GeckoSession) {
        val wasOnTop = popups.lastOrNull() == session
        if (!popups.remove(session)) return
        if (scriptMenu == session) scriptMenu = null
        if (fullscreen == session) setFullscreen(session, false)
        canGoBack -= session
        loaded -= session
        fromSiteLink -= session
        location -= session
        players -= session
        pausedByApp -= session
        setPlaying(session, false)
        frontPopup()
        extensions.unregister(session)
        // Closing inside one of the session's own callbacks isn't safe, so wait a moment.
        mainHandler.post { session.close() }
        // A script link leaves an empty page behind once Violentmonkey takes over. Don't show it.
        // Skip this if another page has just opened on top: that one is still loading.
        if (wasOnTop) popups.lastOrNull()?.let { if (it !in loaded) closePopup(it) }
    }

    /** Loads a page in the main view, reopening the engine page first if it crashed. */
    private fun openMain(url: String) {
        if (!mainSession.isOpen) {
            // The view stays black unless it takes the page again.
            mainView.releaseSession()
            mainSession.open(runtime)
            mainView.setSession(mainSession)
            // Chat only sends alerts when it knows it is off screen.
            mainSession.setActive(visible)
        }
        mainSession.loadUri(url)
    }

    private fun reloadMain() {
        if (mainSession.isOpen) mainSession.reload() else openMain(Links.HOME)
    }

    private fun frontPopup() {
        popupView.releaseSession()
        val top = popups.lastOrNull()
        popupLayer.visibility = if (top == null || isInPictureInPictureMode) View.GONE else View.VISIBLE
        if (top != null) {
            showPopupTitle(top, "")
            popupView.setSession(top)
        }
        // Violentmonkey lists the scripts of the active page, so its own menu must not be that page.
        val active = popups.lastOrNull { it != scriptMenu } ?: mainSession
        extensions.setActive(mainSession, active == mainSession)
        popups.forEach { if (it != scriptMenu) extensions.setActive(it, it == active) }
    }

    /** Outside pages show their address, so you can see who is asking for a login or payment. */
    private fun showPopupTitle(session: GeckoSession, title: String) {
        val url = location[session]
        val outside = url != null && Links.kindOf(url) == Links.Kind.OUTSIDE
        popupTitle.text = if (outside) Uri.parse(url).host.orEmpty() else title
    }

    private fun openInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            toast("No app can open that link")
        }
    }

    private inner class Navigation : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            if (url == null || url == "about:blank") return
            loaded += session
            location[session] = url
            if (session == popups.lastOrNull()) showPopupTitle(session, "")
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@MainActivity.canGoBack[session] = canGoBack
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            // New windows go to onNewSession instead.
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) return GeckoResult.allow()
            val url = request.uri
            when (Links.kindOf(url)) {
                Links.Kind.SITE -> return GeckoResult.allow()
                Links.Kind.SCRIPT -> {
                    if (session != mainSession) return GeckoResult.allow()
                    openInPopup(url)
                }
                Links.Kind.OUTSIDE -> {
                    // The site opens ordinary outside links in a new window. An outside page in the
                    // same window is part of a login or checkout, so it stays here, whoever runs it.
                    val shortcut = request.isRedirect && session in fromSiteLink && session !in loaded
                    if (!shortcut) return GeckoResult.allow()
                    // A shortcut such as /youtube, which only forwards to another site.
                    openInBrowser(url)
                    mainHandler.post { closePopup(session) }
                }
                Links.Kind.OTHER_APP -> openInBrowser(url)
                Links.Kind.BLOCKED -> EventLog.add("Blocked link: ${Uri.parse(url).scheme}:")
            }
            return GeckoResult.deny()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val kind = Links.kindOf(uri)
            // Windows opened by a login or checkout page must stay in the app to finish the job.
            val fromOutside = location[session]?.let(Links::kindOf) == Links.Kind.OUTSIDE
            when {
                kind == Links.Kind.OTHER_APP || (kind == Links.Kind.OUTSIDE && !fromOutside) -> openInBrowser(uri)
                kind == Links.Kind.BLOCKED -> EventLog.add("Blocked new window")
                else -> {
                    // GeckoView opens this one, so it must be returned unopened.
                    val popup = GeckoSession()
                    if (Links.isSite(Uri.parse(uri).host)) fromSiteLink += popup
                    showPopup(popup)
                    return GeckoResult.fromValue(popup)
                }
            }
            return null
        }

        override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
            EventLog.add("Load error ${error.category}/${error.code}: ${Links.safe(uri)}")
            if (session == mainSession) toast("Page failed to load. DGG button > Reload to retry.")
            return null
        }
    }

    private inner class Content : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            if (session == popups.lastOrNull()) showPopupTitle(session, title.orEmpty())
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            toast("Downloading")
            files.save(response) {
                toast(it)
                // A window opened only for a download has nothing to show.
                if (session != mainSession && session !in loaded) closePopup(session)
            }
        }

        override fun onCloseRequest(session: GeckoSession) = closePopup(session)

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) = setFullscreen(session, fullScreen)

        /** Stops a runaway script, so it can't freeze the page. */
        override fun onSlowScript(geckoSession: GeckoSession, scriptFileName: String): GeckoResult<SlowScriptResponse>? {
            EventLog.add("Stopped a stuck script: ${Links.safe(scriptFileName)}")
            return GeckoResult.fromValue(SlowScriptResponse.STOP)
        }

        override fun onCrash(session: GeckoSession) = recover(session, "crashed")

        override fun onKill(session: GeckoSession) = recover(session, "was closed by Android to free memory")
    }

    private fun recover(session: GeckoSession, what: String) {
        EventLog.add("Page $what")
        setPlaying(session, false)
        if (session != mainSession) return closePopup(session)
        // Otherwise the screen stays locked in landscape with the DGG button hidden.
        if (fullscreen == session) setFullscreen(session, false)
        // In the background, wait, unless chat alerts need the page.
        if (!visible && !app.alerts.chatOn) {
            reloadWhenVisible = true
            return
        }
        val now = SystemClock.elapsedRealtime()
        val repeated = lastCrash != 0L && now - lastCrash < 30_000
        lastCrash = now
        if (repeated) {
            reloadWhenVisible = !visible
            toast("The page keeps crashing. Try DGG button > Turn all scripts OFF.")
        } else {
            mainHandler.post { openMain(Links.HOME) }
        }
    }

    /** Keeps the screen on while something is playing. */
    private inner class Media : MediaSession.Delegate {
        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            players[session] = mediaSession
            setPlaying(session, true)
            // A page that reloads in the background may start its video by itself.
            if (!visible) pauseForNow(session) else turns.started()
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) = setPlaying(session, false)
        override fun onStop(session: GeckoSession, mediaSession: MediaSession) = setPlaying(session, false)

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            players -= session
            setPlaying(session, false)
        }
    }

    private fun pauseForNow(session: GeckoSession) {
        players[session]?.pause()
        pausedByApp += session
    }

    private fun setPlaying(session: GeckoSession, on: Boolean) {
        if (on) playing += session else playing -= session
        if (playing.isEmpty()) turns.stopped()
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (playing.isEmpty()) window.clearFlags(flag) else window.addFlags(flag)
        if (session == mainSession) updatePip()
    }

    // ---- Picture-in-picture ---------------------------------------------------------------

    private val canFloat by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    /** Play/pause on the floating window. Touches there never reach the page itself. */
    private val pipButton = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val player = players[mainSession] ?: return
            if (mainSession in playing) player.pause() else player.play()
        }
    }

    private fun listenForPipButton() {
        val filter = IntentFilter(PIP_BUTTON)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pipButton, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            // Older Android has no such flag, so require a permission that only this app holds.
            registerReceiver(pipButton, filter, "$packageName.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", null)
        }
    }

    private fun pipParams(): PictureInPictureParams {
        val isPlaying = mainSession in playing
        val label = if (isPlaying) "Pause" else "Play"
        val icon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val tap = PendingIntent.getBroadcast(
            this, 0, Intent(PIP_BUTTON).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(RemoteAction(Icon.createWithResource(this, icon), label, label, tap)))
        // Android 12+ floats the video by itself when you go home. Older versions use onUserLeaveHint.
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(floatOnLeave && isPlaying)
        return builder.build()
    }

    private fun updatePip() {
        if (canFloat) setPictureInPictureParams(pipParams())
    }

    private fun floatVideo() {
        val floated = try {
            canFloat && enterPictureInPictureMode(pipParams())
        } catch (e: IllegalStateException) {
            false
        }
        if (!floated) toast("Android didn't allow a floating video. Check Picture-in-picture in this app's settings.")
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && canFloat && floatOnLeave && mainSession in playing) floatVideo()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        app.floating = isInPictureInPictureMode
        extensions.setPip(mainSession, isInPictureInPictureMode)
        menuButton.visibility = if (isInPictureInPictureMode || fullscreen != null) View.GONE else View.VISIBLE
        popupLayer.visibility = if (isInPictureInPictureMode || popups.isEmpty()) View.GONE else View.VISIBLE
    }

    private inner class Permissions : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int>? {
            val allow = when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> true
                // Chat's own alert settings. The app's Alerts menu decides what is really shown.
                GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION ->
                    Links.isSite(Uri.parse(perm.uri).host)
                else -> false
            }
            return GeckoResult.fromValue(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        }
    }

    private fun setFullscreen(session: GeckoSession, on: Boolean) {
        fullscreen = if (on) session else null
        menuButton.visibility = if (on || isInPictureInPictureMode) View.GONE else View.VISIBLE
        popupLayer.getChildAt(0).visibility = if (on) View.GONE else View.VISIBLE
        requestedOrientation =
            if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
        }
        root.requestApplyInsets()
    }

    // ---- Views ----------------------------------------------------------------------------

    /** Puts the screen together: the site, the layer for pages in a new window with a bar to close them, and the DGG button. */
    private fun buildViews() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        mainView = GeckoView(this)
        popupView = GeckoView(this)
        root.addView(mainView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        popupTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            isSingleLine = true
            setPadding(dp(12), 0, dp(12), 0)
        }
        val close = Button(this).apply {
            text = "Close"
            setOnClickListener { popups.lastOrNull()?.let(::closePopup) }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(30, 34, 40))
            addView(popupTitle, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        popupLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(popupView, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        root.addView(popupLayer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        menuButton = TextView(this).apply {
            text = "DGG"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = "Debug menu"
            alpha = 0.7f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(40, 90, 140))
            }
            setOnClickListener { showMenu() }
        }
        makeDraggable(menuButton)
        root.addView(menuButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL))

        // Keep the page clear of the status bar, camera cutout and keyboard.
        window.setDecorFitsSystemWindows(false)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val types = WindowInsets.Type.ime() or
                if (fullscreen != null) 0 else WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            val i = insets.getInsets(types)
            view.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsets.CONSUMED
        }
        setContentView(root)
    }

    /** Lets a finger move [view] around. A touch that hardly moves is still a tap. */
    private fun makeDraggable(view: View) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = v.x; startY = v.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) dragging = true
                    if (dragging) {
                        v.x = (startX + e.rawX - downX).coerceIn(0f, maxOf(0f, (root.width - v.width).toFloat()))
                        v.y = (startY + e.rawY - downY).coerceIn(0f, maxOf(0f, (root.height - v.height).toFloat()))
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) v.performClick()
            }
            true
        }
        // Rotation can leave a dragged button off screen, so put it back at its default spot.
        root.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) {
                view.translationX = 0f
                view.translationY = 0f
            }
        }
    }

    // ---- Debug menu -----------------------------------------------------------------------

    /** The DGG button's menu. It holds only what makes sense right now. */
    private fun showMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (landscape && popups.isEmpty() && extensions.canToggleControls(mainSession)) {
            items += (if (extensions.controlsShown(mainSession)) "Hide site controls" else "Show site controls") to {
                extensions.toggleControls(mainSession)
            }
        }
        if (canFloat && mainSession in playing) items += "Float the video" to { floatVideo() }
        items += "Reload" to { reloadMain() }
        items += "Go to Big Screen" to { openMain(Links.HOME) }
        if (extensions.violentmonkey == null) {
            items += "Install Violentmonkey" to {
                toast("Downloading Violentmonkey")
                extensions.installViolentmonkey { toast(it) }
            }
        } else {
            val on = extensions.scriptsOn
            items += (if (on) "Turn all scripts OFF" else "Turn scripts on") to {
                extensions.setScripts(!on) { toast(it); reloadMain() }
            }
            if (on) {
                items += "Script menu" to {
                    if (!extensions.openScriptMenu()) toast("Violentmonkey is still starting. Try again in a moment.")
                }
                items += "Violentmonkey settings" to { extensions.openOptions() }
                items += "Install a script from a link" to { askForScript() }
            }
            items += "Update Violentmonkey" to { extensions.updateViolentmonkey { toast(it) } }
        }
        items += (if (compact) "Use the site's normal layout" else "Use compact layout") to {
            prefs.edit().putBoolean("compact", !compact).apply()
            reloadMain()
        }
        if (canFloat) {
            items += (if (floatOnLeave) "Don't float the video when I leave" else "Float the video when I leave") to {
                prefs.edit().putBoolean("floatOnLeave", !floatOnLeave).apply()
                updatePip()
            }
        }
        items += "Alerts" to { showAlertSettings() }
        items += "View log" to { showLog() }

        AlertDialog.Builder(this)
            .setTitle("Website view")
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun showAlertSettings() {
        val alerts = app.alerts
        val on = booleanArrayOf(alerts.liveOn, alerts.chatOn)
        AlertDialog.Builder(this)
            .setTitle("Alerts")
            .setMultiChoiceItems(
                arrayOf("Stream goes live", "Whispers and mentions (stays connected, uses more battery)"),
                on,
            ) { _, i, checked -> on[i] = checked }
            .setPositiveButton("Save") { _, _ ->
                val chatTurnedOn = on[1] && !alerts.chatOn
                alerts.liveOn = on[0]
                // This is one switch for two settings, so leave them be unless it was changed.
                if (on[1] != alerts.chatOn) alerts.chatOn = on[1]
                if (on[0] || on[1]) alerts.askAndroid(this)
                applyAlertSettings()
                if (chatTurnedOn) explainChatAlerts()
            }
            .setNeutralButton("Send test") { _, _ ->
                alerts.askAndroid(this)
                if (alerts.allowed) alerts.showTest() else toast("Allow notifications for this app, then try again.")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Safe to call often. Must run while the app is on screen. */
    private fun applyAlertSettings() {
        LiveCheck.schedule(app)
        LiveCheck.runSoon(app)
        val chat = app.alerts.chatOn
        // Asks Android to keep the chat page's process when memory runs low.
        mainSession.setPriorityHint(if (chat) GeckoSession.PRIORITY_HIGH else GeckoSession.PRIORITY_DEFAULT)
        if (chat) ChatService.start(this) else ChatService.stop(this)
    }

    private fun explainChatAlerts() {
        AlertDialog.Builder(this)
            .setTitle("One more step")
            .setMessage(
                "In chat, open Settings (the cog) and tick Notification under Whispers, and " +
                    "Notification under Highlights, Focus & Tags.\n\n" +
                    "Alerts arrive while the app is in the background. Swiping it away disconnects chat.",
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun askForScript() {
        val input = EditText(this).apply { setText(Links.SCRIPT_SEARCH) }
        AlertDialog.Builder(this)
            .setTitle("Script page or .user.js link")
            .setView(input)
            .setPositiveButton("Open") { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("https://")) openInPopup(url) else toast("Use a link that starts with https://")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showLog() {
        AlertDialog.Builder(this)
            .setTitle("Log")
            .setMessage(EventLog.text())
            .setPositiveButton("Close", null)
            .setNeutralButton("Share") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, EventLog.text())
                startActivity(Intent.createChooser(send, "Share log"))
            }
            .show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val PIP_BUTTON = "local.dgg.app.PIP_BUTTON"
    }
}
