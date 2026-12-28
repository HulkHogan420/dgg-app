package local.dgg.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.Executors

/** Remembers the PS5 and sends streams there. */
class TvLink(private val home: HomeActivity) {
    private val prefs = home.getSharedPreferences("tv", android.content.Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()

    var address by mutableStateOf(prefs.getString("address", "").orEmpty())
        private set
    private var secret by mutableStateOf(prefs.getString("secret", "").orEmpty())
    val connected get() = secret.isNotEmpty()

    /** The dialog is open, perhaps with something to play once it is done. */
    var asking by mutableStateOf(false)
    private var next: String? = null
    var busy by mutableStateOf(false)
        private set
    var trouble by mutableStateOf("")
        private set

    fun open() {
        next = null
        trouble = ""
        asking = true
    }

    fun close() {
        asking = false
        next = null
    }

    /** Plays [hash] on the PS5, after asking for a code if this phone isn't connected yet. */
    fun play(hash: String) {
        val (site, id) = Tv.target(hash) ?: return home.toast("The PS5 can't play that one")
        if (!connected) {
            open()
            next = hash
            return
        }
        val to = address
        val with = secret
        run({ Tv.play(to, with, site, id) }) { wrong ->
            if (wrong == null) {
                home.toast("Playing on your PS5")
                // Two of the same at once is only an echo.
                if (hash == home.streams.current) home.site.pause()
                close()
                return@run
            }
            if (wrong.again) keep(to, "")
            if (asking) trouble = wrong.message.orEmpty() else home.toast(wrong.message.orEmpty())
        }
    }

    fun connect(typed: String, code: String) {
        val to = Tv.address(typed)
        if (to == null) {
            trouble = "Type the address as the TV shows it, such as 192.168.1.20."
            return
        }
        trouble = ""
        var fresh = ""
        run({ fresh = Tv.connect(to, code) }) { wrong ->
            if (wrong != null) {
                trouble = wrong.message.orEmpty()
                return@run
            }
            keep(to, fresh)
            val waiting = next
            if (waiting != null) play(waiting) else home.toast("Connected to your PS5")
        }
    }

    fun forget() = keep("", "")

    private fun keep(address: String, secret: String) {
        this.address = address
        this.secret = secret
        prefs.edit().putString("address", address).putString("secret", secret).apply()
    }

    private fun run(work: () -> Unit, done: (Tv.Trouble?) -> Unit) {
        if (busy) return
        busy = true
        worker.execute {
            val wrong = try {
                work()
                null
            } catch (e: Tv.Trouble) {
                e
            } catch (e: Exception) {
                Tv.Trouble("That didn't work. Try again.")
            }
            mainHandler.post {
                busy = false
                if (!home.isDestroyed) done(wrong)
            }
        }
    }

    fun stop() = worker.shutdown()
}

@Composable
fun TvDialog(home: HomeActivity) {
    val tv = home.tv
    var typed by remember { mutableStateOf(tv.address) }
    var code by remember { mutableStateOf("") }
    val connected = tv.connected
    AlertDialog(
        onDismissRequest = tv::close,
        title = { Text("Play on PS5") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (connected) {
                    Text("Connected to ${tv.address}. Keep DGG open on the PS5. To send another stream, hold your finger on it in the Streams tab.")
                } else {
                    Text("Open DGG on your PS5, press L1 and choose “Play from your phone”. Then type what the TV shows.")
                    OutlinedTextField(
                        typed, { typed = it.take(40) }, label = { Text("Address") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        code, { new -> code = new.filter(Char::isDigit).take(6) }, label = { Text("Code") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    )
                }
                if (tv.trouble.isNotEmpty()) Text(tv.trouble, color = Look.red, fontSize = 14.sp)
            }
        },
        confirmButton = {
            if (connected) TextButton({ tv.play(home.streams.current) }, enabled = !tv.busy) { Text("Send what I'm watching") }
            else TextButton({ tv.connect(typed, code) }, enabled = !tv.busy && typed.isNotBlank() && code.length == 6) { Text(if (tv.busy) "Connecting…" else "Connect") }
        },
        dismissButton = {
            if (connected) TextButton(tv::forget, enabled = !tv.busy) { Text("Disconnect") } else TextButton(tv::close) { Text("Cancel") }
        },
    )
}
