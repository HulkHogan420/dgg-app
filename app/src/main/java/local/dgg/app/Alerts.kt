package local.dgg.app

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification.MessagingStyle
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

/** Android notifications: channels, on/off settings, and alerts passed on from the site. */
class Alerts(private val context: Context) : WebNotificationDelegate {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var liveOn: Boolean
        get() = prefs.getBoolean("alertLive", false)
        set(value) = prefs.edit().putBoolean("alertLive", value).apply()

    var whispersOn: Boolean
        get() = prefs.getBoolean("alertWhispers", prefs.getBoolean("alertChat", false))
        set(value) = prefs.edit().putBoolean("alertWhispers", value).apply()

    var mentionsOn: Boolean
        get() = prefs.getBoolean("alertMentions", prefs.getBoolean("alertChat", false))
        set(value) = prefs.edit().putBoolean("alertMentions", value).apply()

    /** Either kind needs the app to stay connected. */
    var chatOn: Boolean
        get() = whispersOn || mentionsOn
        set(value) {
            whispersOn = value
            mentionsOn = value
        }

    /** What each person whispered since you last looked, for the alert. */
    private val talks = HashMap<String, List<MessagingStyle.Message>>()

    init {
        val high = NotificationManager.IMPORTANCE_HIGH
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(LIVE, "Stream goes live", high),
                NotificationChannel(WHISPERS, "Whispers", high),
                NotificationChannel(MENTIONS, "Mentions and highlights", high),
                NotificationChannel(SCRIPTS, "Userscripts", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(PLAYING, "Playing in the background", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CONNECTION, "Chat connection", NotificationManager.IMPORTANCE_MIN),
            ),
        )
    }

    val allowed: Boolean get() = manager.areNotificationsEnabled()

    /** Android 13+ asks the user before an app may show notifications. */
    fun askAndroid(activity: Activity) {
        if (Build.VERSION.SDK_INT < 33) return
        val name = Manifest.permission.POST_NOTIFICATIONS
        if (activity.checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(name), 1)
        }
    }

    fun showLive(title: String) = post("live", LIVE, "Destiny is live", title, openApp(stream = true))

    /** Better than go-live alerts silently stopping if the site changes. */
    fun showCheckBroken() = post(
        "broken", LIVE, "Go-live alerts aren't working",
        "The site's live status can't be read. It may have changed, so the app may need an update.",
    )

    fun showWhisper(nick: String, text: String) = talk(nick, text, Person.Builder().setName(nick).build())

    /** Shows your answer in the alert, or why it couldn't be sent. */
    fun showReply(nick: String, text: String) = talk(nick, text, null)

    fun replyFailed(nick: String, why: String) {
        post("failed", WHISPERS, "Your reply to $nick wasn't sent", why, openApp(whisperFrom = nick))
        EventLog.add("Alert shown: a whisper wasn't sent")
    }

    private fun talk(nick: String, text: String, from: Person?) {
        val lines = (talks[nick.lowercase()].orEmpty() + MessagingStyle.Message(text, System.currentTimeMillis(), from)).takeLast(6)
        talks[nick.lowercase()] = lines
        val style = MessagingStyle(Person.Builder().setName("You").build())
        lines.forEach(style::addMessage)
        // Android adds what you typed to this one, so it must be allowed to change.
        val send = PendingIntent.getBroadcast(
            context, nick.lowercase().hashCode(), Intent(context, ReplyReceiver::class.java).putExtra(OPEN_WHISPER, nick),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
        )
        val reply = Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_send), "Reply", send)
            .addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Whisper to $nick").build())
            .build()
        post(whisperTag(nick), WHISPERS, "$nick whispered", text, openApp(whisperFrom = nick)) {
            setStyle(style).addAction(reply).setCategory(Notification.CATEGORY_MESSAGE).setOnlyAlertOnce(from == null)
        }
    }

    /** Once you have opened the conversation, its alert is old news. */
    fun clearWhisper(nick: String) {
        talks.remove(nick.lowercase())
        manager.cancel(whisperTag(nick), 1)
    }

    private fun whisperTag(nick: String) = "whisper-${nick.lowercase()}"

    fun showMention(title: String, text: String) = post("mention", MENTIONS, title, text, openApp(mentions = true))

    fun showTest() = post("test", LIVE, "Test alert", "Alerts from this app will look like this.")

    // The chat page decides when to alert. It does so only while the app is
    // off screen or, thanks to the helper, while the video floats.
    override fun onShowNotification(notification: WebNotification) {
        // Use origin, not source: Gecko may give source as a bare host name. Extras follow a "^".
        val origin = Uri.parse(notification.origin.substringBefore('^'))
        val title = notification.title.orEmpty()
        val channel = when {
            notification.source == null || origin.scheme == "moz-extension" -> SCRIPTS // Violentmonkey, or a script using GM_notification
            !Links.isSite(origin.host) -> return
            (context.applicationContext as App).nativeChat -> return
            title.contains("whispered") -> if (whispersOn) WHISPERS else return
            else -> if (mentionsOn) MENTIONS else return
        }
        post(notification.tag, channel, title, notification.text.orEmpty())
        // The engine may call this from any thread, but show() only works on the main one.
        mainHandler.post { notification.show() }
    }

    // onCloseNotification is ignored on purpose. The site closes its alerts after 8 seconds,
    // which would remove them from the phone before you see them.

    private fun post(
        tag: String, channel: String, title: String, text: String, tap: PendingIntent = openApp(),
        more: Notification.Builder.() -> Unit = {},
    ) {
        val alert = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .apply(more)
            .build()
        manager.notify(tag, 1, alert)
    }

    /** The permanent notification Android requires while the app stays connected in the background. */
    fun connectionNotice(): Notification =
        Notification.Builder(context, CONNECTION)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle("Connected to chat")
            .setContentText("Listening for whispers and mentions")
            .setContentIntent(openApp())
            .setOngoing(true)
            .build()

    /** The player on the lock screen. Android shows it even if this app's alerts are off. */
    fun listenNotice(controls: android.media.session.MediaSession.Token, title: String, playing: Boolean): Notification {
        val tap = PendingIntent.getService(
            context, 0, Intent(context, ListenService::class.java).setAction(ListenService.TOGGLE), PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = Icon.createWithResource(context, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        return Notification.Builder(context, PLAYING)
            .setSmallIcon(R.drawable.ic_alert)
            .setContentTitle(title)
            .setContentIntent(openApp())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(playing)
            .addAction(Notification.Action.Builder(icon, if (playing) "Pause" else "Play", tap).build())
            .setStyle(Notification.MediaStyle().setMediaSession(controls).setShowActionsInCompactView(0))
            .build()
    }

    private fun openApp(stream: Boolean = false, whisperFrom: String? = null, mentions: Boolean = false): PendingIntent {
        val intent = Intent(context, HomeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(OPEN_STREAM, stream)
            .putExtra(OPEN_WHISPER, whisperFrom)
            .putExtra(OPEN_MENTIONS, mentions)
            // The numbers below can be the same for two names, and then this still tells them apart.
            .setIdentifier(whisperFrom?.lowercase())
        // Different request codes, so the different kinds don't overwrite each other.
        return PendingIntent.getActivity(
            context,
            when {
                whisperFrom != null -> whisperFrom.lowercase().hashCode() or 8
                mentions -> 2
                stream -> 1
                else -> 0
            },
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val OPEN_STREAM = "openStream"
        const val OPEN_WHISPER = "openWhisper"
        const val OPEN_MENTIONS = "openMentions"
        const val REPLY = "reply"
        private const val LIVE = "live"
        private const val WHISPERS = "whispers"
        private const val MENTIONS = "mentions"
        private const val SCRIPTS = "scripts"
        private const val PLAYING = "playing"
        private const val CONNECTION = "connection"
    }
}

/** Sends what you typed into a whisper alert. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val nick = intent.getStringExtra(Alerts.OPEN_WHISPER) ?: return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Alerts.REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val home = app.home?.get()?.takeIf { !it.isDestroyed }
        val problem = if (home == null) "The app is closed. Open it to reply." else home.chat.whisper(nick, text)
        // Android waits for the alert to change before it stops showing "sending".
        app.alerts.showReply(nick, if (problem == null) text else "Not sent: $text")
        if (problem != null) app.alerts.replyFailed(nick, problem)
    }
}
