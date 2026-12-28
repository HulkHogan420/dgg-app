package local.dgg.app

import java.lang.ref.WeakReference
import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// What lasts as long as the app itself: the browser engine, the alerts, what is on screen, and the log.

class App : Application() {
    val alerts by lazy { Alerts(this) }

    /** True while any of the app's screens is visible. Read by background checks too. */
    val onScreen get() = screens > 0

    /** Screens overlap briefly when one opens another, so count them. */
    @Volatile
    var screens = 0

    /** True while the native screen's chat is connected. It then handles whisper and mention alerts. */
    var nativeChat = false

    /** The main screen while it exists. Replies from alerts are sent through it. */
    var home: WeakReference<HomeActivity>? = null

    /** True while Website view is on screen. Its own chat is showing then. */
    var website = false

    /** True while only the floating video shows. Alerts still appear then. */
    @Volatile
    var floating = false

    /** One engine per app process. Created on first use so Gecko's child processes never create it. */
    val runtime: GeckoRuntime by lazy {
        val testing = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        GeckoRuntime.create(
            this,
            GeckoRuntimeSettings.Builder()
                // Only in test builds. Otherwise a computer could look inside the logged-in pages.
                .consoleOutput(testing)
                .remoteDebuggingEnabled(testing)
                // Never opens a page without a lock, also when a page forwards to one.
                .allowInsecureConnections(GeckoRuntimeSettings.HTTPS_ONLY)
                .build(),
        ).also { it.webNotificationDelegate = alerts }
    }
}

/** Short in-memory log for the debug menu. Never pass it full URLs: login links contain codes. */
object EventLog {
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(text: String) {
        Log.i("DggApp", text)
        lines.addLast("${time.format(Date())}  $text")
        while (lines.size > 200) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n").ifEmpty { "Nothing logged yet." }
}

val mainHandler = Handler(Looper.getMainLooper())
