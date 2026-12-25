package local.dgg.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.URLUtil
import org.mozilla.geckoview.WebResponse
import java.io.File
import kotlin.concurrent.thread

/** File uploads and downloads for any page, including Violentmonkey's backup and restore. */
class Files(private val activity: Activity) {
    private var waiting: ((List<Uri>) -> Unit)? = null

    /** Shows Android's file picker. [done] gets an empty list if nothing was picked. */
    fun pick(multiple: Boolean, done: (List<Uri>) -> Unit) {
        finish(emptyList())
        waiting = done
        // Pages ask for types in ways Android doesn't always understand, so allow any file.
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            // Opening the picker isn't leaving the app, so don't float the video.
            .addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        try {
            activity.startActivityForResult(intent, PICK)
        } catch (e: ActivityNotFoundException) {
            finish(emptyList())
        }
    }

    fun onResult(requestCode: Int, data: Intent?) {
        if (requestCode != PICK) return
        val clip = data?.clipData
        val picked = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data?.data)
        // The engine reads real files most reliably, so hand it private copies.
        thread {
            val copies = try {
                picked.map(::copy)
            } catch (e: Exception) {
                EventLog.add("Upload failed: ${e.javaClass.simpleName}")
                emptyList()
            }
            mainHandler.post { finish(copies) }
        }
    }

    private fun finish(files: List<Uri>) {
        val done = waiting ?: return
        waiting = null
        done(files)
    }

    private fun copy(source: Uri): Uri {
        val resolver = activity.contentResolver
        val name = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "upload"
        val folder = File(activity.cacheDir, "uploads/${System.nanoTime()}").apply { mkdirs() }
        // File(name).name drops any folders hidden in the name.
        val copy = File(folder, File(name).name.ifEmpty { "upload" })
        val input = resolver.openInputStream(source) ?: error("Can't open the file")
        input.use { from -> copy.outputStream().use { from.copyTo(it) } }
        return Uri.fromFile(copy)
    }

    /** Removes copies left from earlier uploads. */
    fun cleanUp() {
        thread { File(activity.cacheDir, "uploads").deleteRecursively() }
    }

    /** Saves to the phone's Downloads folder. [done] gets a message to show. */
    fun save(response: WebResponse, done: (String) -> Unit) {
        val body = response.body ?: return done("Download failed: empty file")
        val headers = response.headers.mapKeys { it.key.lowercase() }
        val type = headers["content-type"]?.substringBefore(';')?.trim()
        val name = URLUtil.guessFileName(response.uri, headers["content-disposition"], type)
        val resolver = activity.contentResolver
        thread {
            var target: Uri? = null
            val message = try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    if (type != null) put(MediaStore.Downloads.MIME_TYPE, type)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val file = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("No storage")
                target = file
                val output = resolver.openOutputStream(file) ?: error("No storage")
                body.use { from -> output.use { from.copyTo(it) } }
                resolver.update(file, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                "Saved to Downloads: $name"
            } catch (e: Exception) {
                target?.let { resolver.delete(it, null, null) }
                "Download failed: ${e.message}"
            }
            mainHandler.post { done(message) }
        }
    }

    private companion object {
        const val PICK = 10
    }
}
