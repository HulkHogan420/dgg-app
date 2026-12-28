package local.dgg.app

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

// Getting along with the sound of other apps, and keeping the sound on when the app isn't on screen.

/** Takes turns with the sound of other apps, and pauses for calls or when headphones are unplugged. */
class Turns(private val context: Context, private val pause: () -> Unit, private val play: () -> Unit) {
    private val audio by lazy { context.getSystemService(AudioManager::class.java) }
    private var playing = false

    /** It is our turn. */
    private var held = false

    /** Paused for something short, such as a call. Carries on afterwards. */
    private var waiting = false

    private val request by lazy {
        val kind = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(kind).setOnAudioFocusChangeListener(::changed, mainHandler).build()
    }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            EventLog.add("Headphones gone, so paused")
            waiting = false
            pause()
        }
    }

    /** False if Android says no, such as during a call. */
    fun started(): Boolean {
        waiting = false
        if (!playing) {
            playing = true
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(unplugged, filter)
        }
        if (!held) held = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return held
    }

    fun stopped() {
        if (playing) context.unregisterReceiver(unplugged)
        playing = false
    }

    /** Don't carry on by itself any more. */
    fun forget() {
        waiting = false
    }

    fun close() {
        stopped()
        forget()
        if (held) audio.abandonAudioFocusRequest(request)
        held = false
    }

    private fun changed(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                held = true
                if (waiting) play()
                waiting = false
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing) {
                EventLog.add("Paused for another sound")
                waiting = true
                pause()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                held = false
                waiting = false
                if (playing) {
                    EventLog.add("Another app started playing, so paused")
                    pause()
                }
            }
            // For short sounds Android turns us down by itself.
        }
    }
}

/** Keeps the sound playing with the screen off or behind other apps, with buttons on the lock screen. */
class ListenService : Service() {
    private val app get() = application as App
    private val home get() = app.home?.get()?.takeIf { !it.isDestroyed }
    private lateinit var controls: MediaSession
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dgg:listen") }

    @Suppress("DEPRECATION") // The newer kind only works while the screen is on.
    private val wifi by lazy { getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "dgg:listen") }
    private val giveUp = Runnable { home?.site?.stopListening() ?: end() }

    override fun onCreate() {
        super.onCreate()
        controls = MediaSession(this, "DGG")
        controls.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { home?.site?.play() }
            override fun onPause() { home?.site?.pause() }
            override fun onStop() = giveUp.run()
            override fun onCustomAction(action: String, extras: android.os.Bundle?) = giveUp.run()
        })
        controls.isActive = true
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android insists on this call, even if it is no longer needed by now.
        val notice = notice()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (!wanted || home == null) {
            end()
            return START_NOT_STICKY
        }
        current = this
        if (intent?.action == TOGGLE) home?.site?.togglePlay()
        show()
        return START_NOT_STICKY
    }

    private fun notice(): android.app.Notification {
        val streams = home?.streams
        val playing = home?.site?.playing == true
        val title = streams?.nowPlaying ?: "DGG"
        controls.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "DGG").build(),
        )
        controls.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f,
                )
                .addCustomAction(PlaybackState.CustomAction.Builder("stop", "Stop", R.drawable.ic_close).build())
                .build(),
        )
        return app.alerts.listenNotice(controls.sessionToken, title, playing)
    }

    private fun show() {
        getSystemService(android.app.NotificationManager::class.java).notify(NOTICE_ID, notice())
        mainHandler.removeCallbacks(giveUp)
        if (home?.site?.playing == true) {
            if (!awake.isHeld) awake.acquire()
            if (!wifi.isHeld) wifi.acquire()
        } else {
            rest()
            // Paused and forgotten.
            mainHandler.postDelayed(giveUp, 10 * 60 * 1000L)
        }
    }

    private fun rest() {
        if (awake.isHeld) awake.release()
        if (wifi.isHeld) wifi.release()
    }

    private fun end() {
        current = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) = giveUp.run()

    override fun onDestroy() {
        if (current === this) current = null
        mainHandler.removeCallbacks(giveUp)
        rest()
        controls.release()
        super.onDestroy()
    }

    companion object {
        private const val NOTICE_ID = 3
        const val TOGGLE = "toggle"
        private var wanted = false
        private var current: ListenService? = null

        /** Works only just after leaving the app. False if Android refuses. */
        fun start(context: Context): Boolean = try {
            wanted = true
            context.startForegroundService(Intent(context, ListenService::class.java))
            true
        } catch (e: IllegalStateException) {
            wanted = false
            EventLog.add("Android didn't allow playing in the background")
            false
        }

        fun stop() {
            wanted = false
            // If it is still starting, it ends itself.
            current?.end()
        }

        /** After playing or pausing. */
        fun update() {
            current?.show()
        }
    }
}
