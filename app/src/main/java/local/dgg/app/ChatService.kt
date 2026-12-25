package local.dgg.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Stops Android from freezing the app in the background, so the chat page stays connected and can
 * send whisper and mention alerts. While it runs, it also checks for a new stream more often.
 */
class ChatService : Service() {
    private val liveCheck = object : Runnable {
        override fun run() {
            LiveCheck.runSoon(application as App)
            mainHandler.postDelayed(this, 2 * 60 * 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        mainHandler.postDelayed(liveCheck, 2 * 60 * 1000L)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(liveCheck)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notice = (application as App).alerts.connectionNotice()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTICE_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTICE_ID, notice)
        }
        // If Android kills the app, the chat page is gone too, so there is nothing to restart.
        return START_NOT_STICKY
    }

    /** Swiping the app away from recent apps disconnects chat. */
    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    companion object {
        private const val NOTICE_ID = 2

        /** Call only while the app is on screen: Android refuses background starts. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, ChatService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ChatService::class.java))
        }
    }
}
