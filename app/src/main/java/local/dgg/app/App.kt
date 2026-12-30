package local.dgg.app

import java.io.File
import java.lang.ref.WeakReference
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

// What lasts as long as the app itself: the alerts, what is on screen, and the log.

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Up to 1.14 the app brought its own browser engine. What that kept here, such as its login, is of no use now.
        thread {
            for (old in listOf(File(filesDir, "mozilla"), File(cacheDir, "uploads"))) old.deleteRecursively()
        }
    }

    val alerts by lazy { Alerts(this) }

    /** True while any of the app's screens is visible. Read by background checks too. */
    val onScreen get() = screens > 0

    /** Screens overlap briefly when one opens another, so count them. */
    @Volatile
    var screens = 0

    /** The main screen while it exists. Replies from alerts are sent through it. */
    var home: WeakReference<HomeActivity>? = null

    /** True while only the floating video shows. Alerts still appear then. */
    @Volatile
    var floating = false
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
