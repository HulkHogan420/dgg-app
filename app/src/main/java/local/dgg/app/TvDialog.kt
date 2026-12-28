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

/** Connects this phone to the PS5, or sends a stream there. */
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
            else TextButton({ tv.connect(typed, code) }, enabled = !tv.busy && typed.isNotBlank() && code.length == 6) {
                Text(if (tv.busy) "Connecting…" else "Connect")
            }
        },
        dismissButton = {
            if (connected) TextButton(tv::forget, enabled = !tv.busy) { Text("Disconnect") } else TextButton(tv::close) { Text("Cancel") }
        },
    )
}
