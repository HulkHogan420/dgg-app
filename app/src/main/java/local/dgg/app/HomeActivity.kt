package local.dgg.app

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.StorageController
import java.lang.ref.WeakReference

/** Shown over the video for a moment while chat is hidden. [whisperer] is set if it is about a whisper. */
class PopUp(val title: String, val text: String, val whisperer: String?)

/** The app's main screen. The screens are drawn in Screens.kt; this ties them to Android and the site. */
class HomeActivity : ComponentActivity() {
    val app get() = application as App
    val assets by lazy { Assets(applicationContext) }
    val streams = Streams { LiveCheck.runSoon(app) }
    val settings by lazy { Settings(this, { chat.settingsChanged() }) { chat.settingsEdited() } }
    val chat by lazy { Chat(this) }
    val inbox by lazy { Inbox(this) }
    val tv by lazy { TvLink(this) }
    // Without a name of our own, Android would also say which phone this is.
    val updates by lazy {
        val own = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        Updates(applicationContext, own, { String(download(Links.NEWEST, 1_000_000, "DGG")) }) { mainHandler.post(it) }
    }
    lateinit var site: Site
        private set

    /** How chat and whispers reach the site. */
    lateinit var link: Link

    /** The tab being shown. */
    var tab by mutableIntStateOf(0)

    /** Sideways only: chat is hidden so the video gets the whole screen. */
    var panelHidden by mutableStateOf(false)

    var popup by mutableStateOf<PopUp?>(null)
        private set
    private val dropPopUp = Runnable { popup = null }

    fun popUp(new: PopUp) {
        val sideways = resources.configuration.run { screenWidthDp > screenHeightDp }
        if (!settings.popups || !visible || floating || !fullscreen && !(panelHidden && sideways)) return
        popup = new
        mainHandler.removeCallbacks(dropPopUp)
        mainHandler.postDelayed(dropPopUp, 8000)
    }

    fun closePopUp() {
        mainHandler.removeCallbacks(dropPopUp)
        popup = null
    }

    /** Goes to what it was about. */
    fun openPopUp() {
        val nick = popup?.whisperer
        closePopUp()
        if (fullscreen) site.exitFullscreen()
        panelHidden = false
        chat.search = null
        if (nick != null) inbox.openWith(nick) else tab = WATCH
    }

    /** A link being looked at before opening it. */
    var preview by mutableStateOf<Preview?>(null)

    /** Links to pictures, videos and posts show what's behind them first. */
    fun tapLink(link: LinkToken) {
        preview = if (link.warn) null else Preview.of(link, settings.previewAll)
        preview?.load() ?: openLink(link.url)
    }

    /** The page open in the You tab. */
    var page by mutableStateOf(Page.MAIN)

    /** False while Android blocks this app's alerts. */
    var alertsAllowed by mutableStateOf(true)
        private set

    /** Goes up each time this screen is back, as Website view can change some settings too. */
    var returns by mutableIntStateOf(0)
        private set

    var visible = false
        private set
    var floating by mutableStateOf(false)
        private set
    var fullscreen by mutableStateOf(false)
        private set
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val canFloat by lazy { packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    private val login = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) site.reconnect()
    }
    private val sheet = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // The account may have changed there, such as after logging out.
        site.reconnect()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(dark, dark)
        super.onCreate(savedInstanceState)
        site = Site(this) { event, data ->
            if (event.startsWith("dggApi:")) streams.handle(event, data) else chat.handle(event, data)
        }
        link = site
        app.home = WeakReference(this)
        setContent {
            LaunchedEffect(assets.emotes) { chat.emotesChanged() }
            AppTheme { HomeScreen(this) }
        }
        val filter = IntentFilter(PIP_BUTTON)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pipButton, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(pipButton, filter, "$packageName.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", null)
        }
        assets.load()
        site.start()
        // Coming back from the recent apps, Android hands over the alert from back then once more.
        val old = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!old) follow(intent)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        returns++
        app.screens++
        // The phone may have slept through it.
        if (sleepAt in 1..System.currentTimeMillis()) sleep.run()
        site.shown()
        inbox.seen()
        chat.checkSettings()
        updates.check()
        applyAlerts()
    }

    override fun onResume() {
        super.onResume()
        // If the page was closed while away, or while floating, don't wait to start it again.
        site.reopen()
        // The question about allowing alerts may just have been answered.
        alertsAllowed = app.alerts.allowed
    }

    override fun onStop() {
        visible = false
        app.screens--
        site.hidden()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** Goes to what a tapped alert was about. */
    private fun follow(intent: Intent) {
        if (intent.getBooleanExtra(Alerts.OPEN_STREAM, false)) {
            tab = WATCH
            watch("")
        }
        intent.getStringExtra(Alerts.OPEN_WHISPER)?.let(inbox::openWith)
        if (intent.getBooleanExtra(Alerts.OPEN_MENTIONS, false)) {
            tab = WHISPERS
            inbox.showMentions = true
        }
    }

    override fun onDestroy() {
        unregisterReceiver(pipButton)
        tv.stop()
        mainHandler.removeCallbacks(sleep)
        mainHandler.removeCallbacks(dropPopUp)
        ChatService.stop(this)
        site.close()
        super.onDestroy()
    }

    fun watch(hash: String) {
        // Choosing what is already there loads nothing new, so what was held back has to carry on.
        if (settings.videoHidden) showVideo(carryOn = hash == streams.current)
        streams.current = hash
        site.watch(hash)
    }

    /** Gives the video's part of the screen to chat, until [showVideo] or until something is chosen to watch. */
    fun hideVideo() {
        settings.videoHidden = true
        panelHidden = false
        site.holdBack()
    }

    fun showVideo(carryOn: Boolean = true) {
        settings.videoHidden = false
        site.release(carryOn)
    }

    /** Plays something tapped in chat or a whisper. */
    fun play(hash: String) {
        watch(hash)
        chat.closeCard()
        tab = WATCH
    }

    /** Puts a name or a stream in the chat box, and goes there. */
    fun mention(text: String) {
        chat.mention(text)
        chat.search = null
        tab = WATCH
    }

    /** When the video stops by itself. 0 means it doesn't. */
    var sleepAt by mutableLongStateOf(0)
        private set
    private val sleep: Runnable = Runnable {
        stopSleepTimer()
        EventLog.add("Sleep timer stopped the video")
        if (site.listening) site.stopListening() else site.pause()
    }

    fun stopSleepTimer() {
        mainHandler.removeCallbacks(sleep)
        sleepAt = 0
    }

    fun sleepIn(time: Long) {
        stopSleepTimer()
        sleepAt = System.currentTimeMillis() + time
        mainHandler.postDelayed(sleep, time)
    }

    fun openLogin() = login.launch(SheetActivity.intent(this, Links.LOGIN, login = true))

    fun openSheet(url: String) = sheet.launch(SheetActivity.intent(this, url))

    fun openWebsite() = startActivity(Intent(this, MainActivity::class.java))

    fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // ---- Settings -------------------------------------------------------------------------

    var floatOnLeave: Boolean
        get() = prefs.getBoolean("floatOnLeave", true)
        set(value) {
            prefs.edit().putBoolean("floatOnLeave", value).apply()
            updatePip()
        }

    /** Keep the sound on with the screen off, or when the video isn't floating. */
    var listenOnLeave: Boolean
        get() = prefs.getBoolean("listenOnLeave", true)
        set(value) = prefs.edit().putBoolean("listenOnLeave", value).apply()

    /** After an alert setting changed. */
    fun alertsChanged() {
        if (app.alerts.liveOn || app.alerts.chatOn) app.alerts.askAndroid(this)
        applyAlerts()
    }

    /** Forgets the login on this phone. The rest of the site's data stays. */
    fun logOut() {
        val flags = StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.AUTH_SESSIONS
        app.runtime.storageController.clearDataFromBaseDomain(Links.DOMAIN, flags).accept(
            {
                chat.forgetSite()
                site.reload()
            },
            { toast("Couldn't log out. Try Profile > Account instead.") },
        )
    }

    /** Must run while the app is on screen: Android refuses to start the chat service otherwise. */
    private fun applyAlerts() {
        LiveCheck.schedule(app)
        LiveCheck.runSoon(app)
        if (app.alerts.chatOn) ChatService.start(this) else ChatService.stop(this)
    }

    // ---- Video ----------------------------------------------------------------------------

    fun showFullscreen(on: Boolean) {
        fullscreen = on
        requestedOrientation =
            if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        showBars()
    }

    /** True while a phone lies on its side. The clock would cover the video then. */
    var sideways = false
        set(value) {
            if (field == value) return
            field = value
            showBars()
        }

    private fun showBars() {
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            show(WindowInsets.Type.systemBars())
            if (fullscreen) hide(WindowInsets.Type.systemBars()) else if (sideways) hide(WindowInsets.Type.statusBars())
        }
    }

    fun onPlayingChanged() {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (site.playing) window.addFlags(flag) else window.clearFlags(flag)
        updatePip()
    }

    /** Play/pause on the floating window. */
    private val pipButton = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = site.togglePlay()
    }

    private fun pipParams(): PictureInPictureParams {
        val playing = site.playing
        val label = if (playing) "Pause" else "Play"
        val icon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val tap = PendingIntent.getBroadcast(
            this, 0, Intent(PIP_BUTTON).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(RemoteAction(Icon.createWithResource(this, icon), label, label, tap)))
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(floatOnLeave && playing)
        return builder.build()
    }

    private fun updatePip() {
        if (canFloat) setPictureInPictureParams(pipParams())
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && canFloat && floatOnLeave && site.playing) {
            runCatching { enterPictureInPictureMode(pipParams()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        floating = isInPictureInPictureMode
        app.floating = isInPictureInPictureMode
        inbox.seen()
        // Closed with its X, so it should stop. Turning the screen off doesn't come here.
        if (!isInPictureInPictureMode && !visible) site.stopListening()
    }

    companion object {
        const val WATCH = 0
        const val STREAMS = 1
        const val WHISPERS = 2
        const val YOU = 3
        private const val PIP_BUTTON = "local.dgg.app.NATIVE_PIP_BUTTON"
    }
}
