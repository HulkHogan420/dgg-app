package local.dgg.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.concurrent.thread

// Looks now and then whether Destiny went live, also while the app is closed.

/** Runs about every 15 minutes, even when the app is closed. It never starts the browser engine. */
class LiveCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            LiveCheck.run(application as App)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

object LiveCheck {
    private const val JOB_ID = 1
    private const val SAME_STREAM_SECONDS = 30 * 60
    private const val FAILURES_BEFORE_WARNING = 8
    private val dateFormats = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ"),
        DateTimeFormatter.ISO_OFFSET_DATE_TIME,
    )

    /** Turns the background check on or off to match the setting. */
    fun schedule(app: App) {
        val jobs = app.getSystemService(JobScheduler::class.java)
        if (!app.alerts.liveOn) {
            jobs.cancel(JOB_ID)
            // Forget the last stream, so turning alerts back on starts fresh.
            app.getSharedPreferences("live", Context.MODE_PRIVATE).edit().clear().apply()
            return
        }
        if (jobs.getPendingJob(JOB_ID) != null) return
        jobs.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(app, LiveCheckJob::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build(),
        )
    }

    fun runSoon(app: App) {
        if (app.alerts.liveOn) thread { run(app) }
    }

    /** Asks the site whether a new stream has started. Call from a background thread. */
    @Synchronized
    fun run(app: App) {
        if (!app.alerts.liveOn) return
        val prefs = app.getSharedPreferences("live", Context.MODE_PRIVATE)
        val streams = try {
            findLiveStreams(JSONObject(fetch()).getJSONObject("data"))
        } catch (e: IOException) {
            // Usually just a bad connection.
            EventLog.add("Live check: no connection")
            return
        } catch (e: Exception) {
            EventLog.add("Live check failed: ${e.message}")
            val failures = prefs.getInt("failures", 0) + 1
            prefs.edit().putInt("failures", failures).apply()
            if (failures == FAILURES_BEFORE_WARNING) app.alerts.showCheckBroken()
            return
        }

        val firstCheck = !prefs.contains("wasLive")
        val wasLive = prefs.getBoolean("wasLive", false)
        val last = prefs.getLong("startedAt", 0)
        // YouTube and Kick start seconds apart, so use whichever started first.
        val startedAt = streams.mapNotNull(::startOf).minOrNull()
        val now = System.currentTimeMillis() / 1000
        val isNew = streams.isNotEmpty() && isNew(startedAt, last, prefs.getLong("seenLive", last), wasLive, now)
        prefs.edit().apply {
            putInt("failures", 0)
            putBoolean("wasLive", streams.isNotEmpty())
            if (streams.isNotEmpty()) putLong("seenLive", now)
            if (isNew && startedAt != null) putLong("startedAt", startedAt)
        }.apply()

        // Stay quiet if it was already live when alerts were turned on, or the full app is on screen.
        if (!isNew || firstCheck || (app.onScreen && !app.floating)) return
        val title = streams.firstNotNullOfOrNull { (it.opt("status_text") as? String)?.ifBlank { null } }
        app.alerts.showLive(title ?: "Tap to watch")
        EventLog.add("Go-live alert shown")
    }

    /** A stream that drops and soon restarts is the same one, however long it had been going. Times are in seconds. */
    fun isNew(startedAt: Long?, lastStart: Long, seenLive: Long, wasLive: Boolean, now: Long): Boolean =
        if (startedAt != null) startedAt > maxOf(lastStart, seenLive) + SAME_STREAM_SECONDS
        else !wasLive && now > seenLive + SAME_STREAM_SECONDS

    /** Finds anything marked live, whatever it is called, so new platforms count automatically. */
    private fun findLiveStreams(json: JSONObject): List<JSONObject> {
        if (json.opt("live") == true) return listOf(json)
        return json.keys().asSequence().toList().flatMap { key ->
            json.optJSONObject(key)?.let(::findLiveStreams).orEmpty()
        }
    }

    private fun startOf(stream: JSONObject): Long? {
        val text = stream.opt("started_at") as? String ?: return null
        return dateFormats.firstNotNullOfOrNull { format ->
            try {
                OffsetDateTime.parse(text, format).toEpochSecond()
            } catch (e: DateTimeParseException) {
                null
            }
        }
    }

    private fun fetch(): String {
        val connection = URL(Links.LIVE_STATUS).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            val code = connection.responseCode
            if (code >= 500) throw IOException("Site is down")
            if (code != 200) error("HTTP $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
